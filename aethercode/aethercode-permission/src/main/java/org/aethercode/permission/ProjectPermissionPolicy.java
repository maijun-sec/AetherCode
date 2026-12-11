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

package org.aethercode.permission;

import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.plan.PlanReview;
import org.aethercode.core.tool.Tool;
import org.aethercode.permission.categorize.CategoryResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Permission policy that combines project / user settings (allow/deny/ask rules) with the
 * session-wide {@link PermissionMode}. Wire it as the engine's policy and you get the
 * canonical Claude Code decision flow.
 */
public class ProjectPermissionPolicy implements PermissionPolicy {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectPermissionPolicy.class);

    private final SettingsPermissions rules;
    private final PermissionMode mode;
    /** volatile so a daemon can swap the prompter after
     *  construction (the JSON-RPC daemon replaces the JLine
     *  prompter with a JsonRpcPermissionPrompter once the
     *  dispatcher is wired).
     *
     *  ★ NO PROMPTER ⇒ EVERY CALL IS ALLOWED ★ when this is null there
     *  is nobody to ask, so the ask path returns Allow -- read-only and
     *  mutating tools alike (see resolveAsk). This used to be described
     *  the other way round ("ask is auto-denied"), which is the opposite
     *  of what the code does: a reader who believes it makes a safety
     *  decision on a false premise. */
    private volatile ToolPermissionPrompter prompter; // may be null -> every ask is ALLOWED

    /** ★ R466: the "nobody is asking" warning is emitted once per policy
     *  instance -- a swap (a mode change) rebuilds the policy, so a fresh
     *  instance warns again, and a prompter that arrives later silences
     *  it. */
    private volatile boolean warnedNoPrompter;

    public ProjectPermissionPolicy(SettingsPermissions rules, PermissionMode mode, ToolPermissionPrompter prompter) {
        this.rules = rules == null ? SettingsPermissions.empty() : rules;
        this.mode = mode == null ? PermissionMode.DEFAULT : mode;
        this.prompter = prompter;
    }

    /** accessor for the live rules (used by MatrixPermissionPolicy.withMatrix
     *  and by AetherCodeMethods.permissionPolicyOverride, which used to
     *  reach in with reflection because this was package-private). */
    public SettingsPermissions rules() { return rules; }

    /** replace the prompter (e.g. swap a JLine prompter for
     *  a JSON-RPC one when the daemon starts). */
    public void setPrompter(ToolPermissionPrompter p) { this.prompter = p; }
    public ToolPermissionPrompter prompter() { return prompter; }
    /** expose the live permission mode so callers rebuilding
     *  the policy (e.g. {@code AetherCodeMethods.permissionPolicyOverride})
     *  can keep the same mode while swapping the rules. */
    public PermissionMode mode() { return mode; }

    /** return a copy of this policy with the mode replaced.
     *  Used by {@code AetherCodeMethods.setPermissionMode} so the
     *  runtime mode change actually reaches the live policy — before
     *  this, the RPC only updated {@code AppState.permissionMode} and
     *  the policy kept the mode it was constructed with, so a user
     *  switching to ACCEPT_TASK or BYPASS_PERMISSIONS still saw
     *  every tool call prompt because the policy was still DEFAULT.
     *  The new instance shares the same {@code prompter} reference
     *  (still the same JSON-RPC bridge) and the same {@code rules}
     *  object, so no I/O happens during the swap. The volatile
     *  sub-task id is also copied so an in-flight sub-task
     *  boundary is preserved across the swap. */
    public ProjectPermissionPolicy withMode(PermissionMode newMode) {
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                this.rules, newMode == null ? PermissionMode.DEFAULT : newMode, this.prompter);
        if (this.currentSubTaskId != null) {
            p.currentSubTaskId = new java.util.concurrent.atomic.AtomicReference<>(this.currentSubTaskId.get());
        }
        return p;
    }

    /**
     * return a copy of this policy with the RULE LIST replaced, keeping
     * the mode and the prompter.
     *
     * <p>This is the rule-side twin of {@link #withMode(PermissionMode)}.
     * It exists because a caller that rebuilds the policy to add one
     * allow/deny rule has to reproduce EVERY other capability of the
     * live policy — and a subclass may hold capabilities the base
     * class knows nothing about (the {@link MatrixPermissionPolicy}
     * holds a permission matrix and a skip-confirmation registry).
     * Rebuilding from the base class instead of calling a copy-method
     * silently DROPS those capabilities: the matrix stops being
     * consulted, so a path the user denied in {@code config.json}
     * becomes allowed.
     *
     * <p>Subclasses MUST override this so the copy keeps their extra
     * state — that is the whole point of the method. The base
     * implementation copies the mode, the prompter, and the in-flight
     * sub-task id (the same set {@code withMode} copies).
     */
    public ProjectPermissionPolicy withRules(SettingsPermissions newRules) {
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                newRules == null ? SettingsPermissions.empty() : newRules,
                this.mode, this.prompter);
        if (this.currentSubTaskId != null) {
            p.currentSubTaskId = new java.util.concurrent.atomic.AtomicReference<>(this.currentSubTaskId.get());
        }
        return p;
    }

    /** install the live sub-task id used by ACCEPT_TASK. */
    @Override
    public void setCurrentSubTaskId(String subTaskId) {
        if (this.currentSubTaskId == null) {
            synchronized (this) {
                if (this.currentSubTaskId == null) {
                    this.currentSubTaskId = new java.util.concurrent.atomic.AtomicReference<>();
                }
            }
        }
        this.currentSubTaskId.set(subTaskId);
    }

    /** read the live sub-task id (for tests + the orchestrator
     *  deciding whether to fire a boundary notification). */
    public String currentSubTaskId() {
        return currentSubTaskId == null ? null : currentSubTaskId.get();
    }

    public CompletableFuture<PermissionResult> check(Tool tool, Map<String, Object> input, Tool.CallContext ctx) {
        String prompt = extractPrompt(tool, input);

        // ★ R477: THE CATEGORY DIMENSION ★ a rule may name a category
        // ("allow all shell.package_install"), and matching such a
        // rule needs the call's categories.  They come from the rule
        // table -- and they are computed ONLY when some rule actually
        // names one, because this method runs on every tool call and
        // categorising is not free.
        //
        // ★ null MEANS "NOT COMPUTED" ★ the ask path reads null as
        // "categorise it yourself"; an EMPTY categorisation is the
        // honest "no rule fired".
        CategoryResult categorization = CategoryMatcher.needsCategories(rules.deny, rules.ask, rules.allow)
                ? CategoryMatcher.categorize(tool, input)
                : null;
        List<String> categories = categorization == null ? List.of() : categorization.categories();

        // 1. deny rules
        for (Rule r : rules.deny) {
            if (r.matches(tool.name(), prompt, categories)) {
                String msg = r.reason() != null ? r.reason() : "denied by rule for " + tool.name();
                PermissionResult deny = PermissionResult.Deny.of(msg);
                auditDecision(tool, deny, msg, input);
                return CompletableFuture.completedFuture(deny);
            }
        }
        // 2. ask rules
        for (Rule r : rules.ask) {
            if (r.matches(tool.name(), prompt, categories)) {
                return resolveAsk(tool, input, "ask rule: " + tool.name(), ctx, categorization);
            }
        }
        // 3. allow rules
        for (Rule r : rules.allow) {
            if (r.matches(tool.name(), prompt, categories)) {
                PermissionResult allow = new PermissionResult.Allow(input);
                auditDecision(tool, allow,
                        r.reason() != null ? r.reason() : "allow rule matched: " + tool.name(), input);
                return CompletableFuture.completedFuture(allow);
            }
        }
        // 4. fall back to mode
        return switch (mode) {
            case BYPASS_PERMISSIONS, AUTO_READ_ONLY -> {
                PermissionResult allow = new PermissionResult.Allow(input);
                auditDecision(tool, allow, "permission mode: " + mode.name(), input);
                yield CompletableFuture.completedFuture(allow);
            }
            // ACCEPT_EDITS is the "smart permission" mode
            // (UI label "智能授权"). It auto-allows read-only
            // tools and bash read-only commands, and asks
            // for anything that mutates state. The split
            // mirrors the user's three-tier mental model:
            //   - Read tools (file_read, glob, grep, list,
            //     web_search) → Allow
            //   - Bash read-only commands (ls, cat, pwd,
            //     find, head, tail, grep, wc, stat, df,
            //     du, tree, etc. and no `>` / `|` / `&&`
            //     / `rm` / `mv`) → Allow
            //   - Mutating bash, file_write, file_edit,
            //     web write → Ask
            //   - Critical (rm -rf, sudo, mkfs) → Ask
            // legacy, ACCEPT_EDITS auto-allowed every tool,
            // which defeated the mode. Now the user can
            // switch to ACCEPT_EDITS and stop being asked
            // for `ls` and `cat`.
            case ACCEPT_EDITS -> resolveSmart(tool, input, ctx, categorization);
            // ASK_BEFORE_TOOL is the explicit "interrupt me before
            // every non-read-only tool call" mode. It routes through the
            // same resolveAsk path as DEFAULT / PLAN but the name is
            // discoverable in the TUI's status bar (the user can read
            // "ASK_BEFORE_TOOL" and immediately know they will be
            // prompted) and is the value the suggester now recommends
            // for empty / exploration projects (was DEFAULT).
            case DEFAULT, ASK_BEFORE_TOOL, PLAN -> resolveAsk(tool, input, tool.name() + " requires approval", ctx, categorization);
            // ACCEPT_TASK auto-allows everything within the
            // current sub-task. The orchestrator tags every call
            // with the current sub-task id (in ctx.extras); if the
            // call's id matches the active one, we auto-allow.
            // When a new sub-task starts the engine pushes a fresh
            // "task boundary" notification and the user gets ONE
            // decision prompt for the next tool call in that new
            // sub-task.
            case ACCEPT_TASK -> resolveAcceptTask(tool, input, ctx, categorization);
        };
    }

    /**
     * ACCEPT_TASK resolution. Auto-allow if the call belongs
     * to the currently-active sub-task (the engine sets the id
     * via {@code ctx.setExtra("subTaskId", id)} right before the
     * call). Otherwise, surface a single ask so the user can
     * either allow the new sub-task or deny it.
     *
     * <p>If the engine doesn't tag the call with a sub-task id
     * (e.g. legacy callers or test stubs), we fall back to
     * auto-allow — this matches the spirit of "ACCEPT_TASK" and
     * avoids spurious prompts.
     */
    /**
     * the "smart permission" policy (the UI label
     * is "智能授权"). Auto-allow read-only tools + bash
     * read-only commands; ask for anything that mutates.
     * See the doc on the {@code ACCEPT_EDITS} arm in
     * {@link #check(Tool, Map, Tool.CallContext)} for the
     * full mental model.
     */
    private CompletableFuture<PermissionResult> resolveSmart(
            Tool tool, Map<String, Object> input, Tool.CallContext ctx, CategoryResult categorization) {
        // The Tool interface's isReadOnly(input) is the
        // canonical signal. BashTool overrides it to
        // classify the command against a documented
        // read-only whitelist (ls, cat, pwd, find, …) and
        // refuse any shell metachar / destructive token
        // (>, |, &&, rm, mv, …). Other read-only tools
        // (file_read, glob, grep, web_search, …) override
        // isReadOnly to return true directly. Anything
        // else falls through to the ask path.
        //
        // We don't need to know the tool's specific name
        // or import the bash classifier — the Tool
        // interface's default method routes to the right
        // implementation per tool. This also avoids a
        // circular dependency between aethercode-permission
        // and aethercode-tools.
        if (tool.isReadOnly(input)) {
            PermissionResult allow = new PermissionResult.Allow(input);
            auditDecision(tool, allow, "ACCEPT_EDITS: read-only tool", input);
            return CompletableFuture.completedFuture(allow);
        }
        // Everything else (file_write, file_edit,
        // mutating bash, web write, etc.) — ask.
        return resolveAsk(tool, input, tool.name() + " requires approval (智能授权模式)", ctx, categorization);
    }

    private CompletableFuture<PermissionResult> resolveAcceptTask(
            Tool tool, Map<String, Object> input, Tool.CallContext ctx, CategoryResult categorization) {
        Object ctxTaskId = ctx == null ? null : ctx.extra("subTaskId");
        // No sub-task tag = treat as "in the current task" = auto-allow.
        if (ctxTaskId == null) {
            PermissionResult allow = new PermissionResult.Allow(input);
            auditDecision(tool, allow, "ACCEPT_TASK: no sub-task tag", input);
            return CompletableFuture.completedFuture(allow);
        }
        Object currentTaskId = currentSubTaskId == null ? null : currentSubTaskId.get();
        if (currentTaskId != null && currentTaskId.equals(ctxTaskId)) {
            // Same sub-task as before — auto-allow, the user has
            // already approved this scope.
            PermissionResult allow = new PermissionResult.Allow(input);
            auditDecision(tool, allow, "ACCEPT_TASK: same sub-task", input);
            return CompletableFuture.completedFuture(allow);
        }
        // Different sub-task (or the first call in a new one).
        // Ask the user. If they allow, the engine updates
        // currentSubTaskId to the new value via setCurrentSubTaskId.
        return resolveAsk(tool, input, "new sub-task boundary: " + tool.name() + " requires approval", ctx, categorization);
    }

    /**
     * the live "current sub-task id" used by ACCEPT_TASK.
     * Set by the engine right after a SubTaskStart event fires.
     * The next permission check that comes in with a DIFFERENT
     * sub-task id in its ctx.extras will be promoted to an ask.
     *
     * <p>Volatile + AtomicReference because the orchestrator
     * thread may update it between permission checks on the same
     * tool call (race on rapid task transitions is harmless —
     * we'll just ask one extra time at worst).
     */
    private volatile java.util.concurrent.atomic.AtomicReference<String> currentSubTaskId;

    private CompletableFuture<PermissionResult> resolveAsk(
            Tool tool, Map<String, Object> input, String question, Tool.CallContext ctx,
            CategoryResult categorization) {
        if (prompter == null) {
            // ★ R466: THE DANGEROUS DEFAULT, MADE VISIBLE ★ there is nobody
            // to ask, so the call is ALLOWED -- read-only and mutating alike.
            // This is what the code has always done; what changed is that
            // the description now says it, and an operator learns about it
            // instead of discovering it by accident.
            warnNoPrompterOnce(tool);
            PermissionResult allow = new PermissionResult.Allow(input);
            auditDecision(tool, allow, "no prompter installed: auto-allow", input);
            return CompletableFuture.completedFuture(allow);
        }
        if (tool.isReadOnly(input)) {
            // Read-only tools never need a prompt — auto-allow.
            PermissionResult allow = new PermissionResult.Allow(input);
            auditDecision(tool, allow, "read-only tool: auto-allow", input);
            return CompletableFuture.completedFuture(allow);
        }
        // ★ R466: THIS IS THE ONE PLACE THE POLICY ASKS THE USER ★ every
        // ask route ends here (an ask rule, the DEFAULT / ASK_BEFORE_TOOL /
        // PLAN modes, ACCEPT_EDITS on a mutating tool, an ACCEPT_TASK
        // boundary), so this is the only place where "an ask happened" is a
        // fact rather than an inference. The tool executor cannot count it:
        // by the time the result reaches the executor the question has
        // already been asked and answered, so the executor only ever sees
        // Allow or Deny.
        countAsk(ctx);
        // ★ R477: hand the categorisation down, so the ask path does
        // not categorise the call a second time when the policy
        // already had to (a category rule exists).
        // ★ R481: THE PROMPTER OWNS THE AUDIT OF WHAT IT DECIDED ★ the
        // answer (or the risk auto-approval) is produced down there, and
        // only down there is it known WHO produced it -- a human or the
        // risk policy.  Auditing it here would mean writing "user" for
        // an auto-approval nobody was asked about.
        // ★ R493: A PLAN IS REVIEWED, NOT PERMITTED ★ the question the
        // user is asked is not "may this tool run" but "is this the
        // plan you want".  The prompter publishes the plan's own
        // answers when it sees a plan proposal, so the policy only has
        // to recognise one and ask the plan's question.
        if (tool.isPlanProposal(input)) {
            String proposed = PlanReview.shape(input);
            String current = currentPlanShape(ctx);
            if (PlanReview.samePlan(proposed, current)) {
                // ★ THE SAME PLAN THE SESSION ALREADY HOLDS ★ the model
                // rewrites the whole list on every call, so asking about
                // each write would make the review noise.  The list is
                // only written when the plan tool runs, so the list IS
                // the plan the user accepted.
                PermissionResult allow = new PermissionResult.Allow(input);
                auditDecision(tool, allow, "plan review: the session already holds this plan", input);
                return CompletableFuture.completedFuture(allow);
            }
            return prompter.ask(tool, input, PlanReview.question(tool.name(), input), categorization);
        }
        return prompter.ask(tool, input, question, categorization);
    }

    /**
     * ★ R493: THE PLAN THE SESSION ALREADY HOLDS ★
     *
     * <p>Read from the call context's {@code app_state} extra -- the
     * session's own todo list, which the plan tool writes when it
     * runs.  A context without that extra (a legacy caller, a test
     * stub) has no plan, so every proposal is a new plan and is
     * reviewed.
     */
    private static String currentPlanShape(Tool.CallContext ctx) {
        if (ctx == null) return "";
        Object appState = ctx.extra("app_state");
        if (appState instanceof org.aethercode.core.app.AppState as) {
            return PlanReview.shapeOfItems(as.todoList());
        }
        return "";
    }

    /**
     * ★ R481: LEAVE A TRACE OF THE DECISION ★ the audit log is the
     * only place that says "this call was allowed (or denied), by this
     * actor, for this reason" -- before this round the daemon decided
     * every tool call and said NOTHING about it anywhere.
     *
     * <p>The trail is the process-wide {@link PermissionAuditLog}, so
     * a policy copy ({@code withMode} / {@code withRules}) cannot drop
     * it.  Best-effort by design: an audit failure must never change
     * or break a permission decision.
     *
     * @param tool   the tool that was called
     * @param result the verdict -- its type is the decision
     * @param reason why (the rule's text, the mode name, ...)
     * @param input  the call's input
     */
    protected void auditDecision(Tool tool, PermissionResult result, String reason,
                                 Map<String, Object> input) {
        PermissionAuditLog log = PermissionAuditLog.current();
        if (log == null) return;
        try {
            log.record(tool == null ? null : tool.name(), result,
                    PermissionAuditLog.ACTOR_SYSTEM, reason, input);
        } catch (RuntimeException e) {
            LOG.warn("permission audit: record failed: {}", e.toString());
        }
    }

    /**
     * ★ R466: COUNT THE ASK WHERE THE ASK HAPPENS ★ the collector
     * arrives through the call context's extras -- the same seam the
     * sub-agent spawn counter uses. Absent (tests, the legacy path) it
     * counts nothing, and the tool call still proceeds exactly as before.
     */
    private static void countAsk(Tool.CallContext ctx) {
        if (ctx == null) return;
        org.aethercode.core.metrics.MetricsCollector mc =
                ctx.extra(org.aethercode.core.metrics.MetricsCollector.EXTRAS_KEY);
        if (mc != null) mc.incPermissionAsk();
    }

    /**
     * ★ R466: MAKE THE SILENT DEFAULT VISIBLE ★ warned once per policy
     * instance. Before this, "no prompter installed" meant "every mutating
     * tool call runs unconfirmed", and nothing in the logs said so.
     */
    private void warnNoPrompterOnce(Tool tool) {
        if (warnedNoPrompter) return;
        warnedNoPrompter = true;
        LOG.warn("permission: no prompter installed => allowing {} without asking the user",
                tool == null ? "?" : tool.name());
    }

    private static String extractPrompt(Tool tool, Map<String, Object> input) {
        // Tool-specific prompt extraction. Most tools name the relevant field the same way the
        // TS source does: bash -> "command"; file_* -> "file_path".
        String name = tool.name();
        if (name.equalsIgnoreCase("bash") || name.equalsIgnoreCase("shell")) {
            return str(input.get("command"));
        }
        if (name.equalsIgnoreCase("file_read")
                || name.equalsIgnoreCase("file_edit")
                || name.equalsIgnoreCase("file_write")) {
            return str(input.get("file_path"));
        }
        if (name.equalsIgnoreCase("web_fetch")) {
            return str(input.get("url"));
        }
        return null;
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }
}
