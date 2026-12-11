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

package org.aethercode.protocol.permissions;

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.plan.PlanReview;
import org.aethercode.core.tool.Tool;
import org.aethercode.permission.CategoryMatcher;
import org.aethercode.permission.PermissionAuditLog;
import org.aethercode.permission.ToolPermissionPrompter;
import org.aethercode.permission.categorize.CategoryResult;
import org.aethercode.permission.categorize.RiskExplanation;
import org.aethercode.permission.prompt.ConsentOption;
import org.aethercode.permission.prompt.ConsentOptionMatrix;
import org.aethercode.permission.prompt.PlanOptionMatrix;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.methods.AetherCodeMethods.PermissionDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * a {@link ToolPermissionPrompter} that bridges the in-process
 * permission ask to the JSON-RPC client.
 *
 * <p>When the engine's {@code ProjectPermissionPolicy} needs to ask
 * the user, it delegates to this prompter. We:
 * <ol>
 *   <li>Emit a {@code permission_request} notification carrying the
 *       tool name, the input, a reason, and a risk level.</li>
 *   <li>Return a {@link CompletableFuture} that resolves when the
 *       client calls {@code permissionResponse} with the matching
 *       {@code requestId}.</li>
 * </ol>
 *
 * <p>If the client never replies, the future times out (default
 * 60s) and we deny. This keeps a hung client from blocking the
 * daemon's worker thread.
 */
public class JsonRpcPermissionPrompter implements ToolPermissionPrompter {

    private static final Logger LOG = LoggerFactory.getLogger(JsonRpcPermissionPrompter.class);

    // ★ R477: THE RULE TABLE HAS ONE OWNER ★ `CategoryMatcher` in the
    // permission module holds the single `RiskCategorizer` instance.
    // This class used to hold its own static one, and the policy held
    // none -- so the table was reachable from here only, and the
    // policy could not match a category rule at all.  Now the policy
    // asks the same table the prompter asks.

    private final AetherCodeMethods methods;
    private final long timeoutMs;

    /**
     * ★ R477: the project label the consent matrix puts in its
     * "for this project (...)" labels.  Null means "this project"
     * with no name.
     */
    private final String projectId;

    public JsonRpcPermissionPrompter(AetherCodeMethods methods) {
        // default timeout raised from 60s to 5min
        // (300_000ms). 60s was the binding constraint
        // for headless / scripted runs — a model mid-
        // tool-sequence with 5+ pending bash asks would
        // see the 60s timer fire and the engine would
        // deny the call, breaking the run. 5min leaves
        // room for a single tool sequence to complete
        // even with mid-sequence thinking pauses.
        // Interactive TUI runs are unaffected — they
        // respond in <1s in practice.
        this(methods, 300_000L, null);
    }

    /** ★ R477: the prompter with the project label the consent
     *  matrix labels its project-scope answers with. */
    public JsonRpcPermissionPrompter(AetherCodeMethods methods, String projectId) {
        this(methods, 300_000L, projectId);
    }

    public JsonRpcPermissionPrompter(AetherCodeMethods methods, long timeoutMs) {
        this(methods, timeoutMs, null);
    }

    public JsonRpcPermissionPrompter(AetherCodeMethods methods, long timeoutMs, String projectId) {
        this.methods = methods;
        this.timeoutMs = timeoutMs;
        this.projectId = projectId;
    }

    @Override
    public CompletableFuture<PermissionResult> ask(Tool tool, Map<String, Object> input, String question) {
        return ask(tool, input, question, null);
    }

    /**
     * ★ R477: the ask, with the categorisation the policy already
     * computed (or {@code null} when the policy did not compute one).
     */
    @Override
    public CompletableFuture<PermissionResult> ask(Tool tool, Map<String, Object> input, String question,
                                                    CategoryResult categorization) {
        if (methods == null) {
            // R388m: the daemon has NO client to ask. Nobody can approve,
            // so the reason must SAY that — and must tell the model not
            // to retry, or the model re-emits the same tool call and the
            // run loops. The wording matches the clients' contract
            // (`permissionDeadline.ts` / `nobodyCanApproveReason`) so the
            // model reads one sentence whichever path denied it.
            String noClientReason = "permission denied: no one can approve the '" + tool.name()
                    + "' call in this session. There is no JSON-RPC client connected, "
                    + "so the ask was answered automatically with deny. "
                    + "DO NOT retry this tool call — the answer will be the same every time. "
                    + "Either (1) tell the user what you wanted to do so they can re-run it "
                    + "with permission, or (2) pick a different tool or approach that does "
                    + "not require permission.";
            // ★ R481: nobody was asked — the SYSTEM denied it, so the
            // actor is the system, not a user.
            audit(tool, input, PermissionResult.Deny.of(noClientReason),
                    PermissionAuditLog.ACTOR_SYSTEM, "no JSON-RPC client: deny");
            return CompletableFuture.completedFuture(PermissionResult.Deny.of(noClientReason));
        }
        // classify risk so the TUI can render a danger icon.
        // R470 / B48: the level has ONE owner -- `ToolRisk` in the
        // permission module, next to the vocabulary it is expressed
        // in.  This class used to compute it inline, which meant two
        // modules and two vocabularies (the ask path could say
        // "critical"; the shared `Risk` enum could not parse it).
        String riskLevel = org.aethercode.permission.categorize.ToolRisk
                .level(tool.name(), input).wire();
        // short-circuit low-risk tool calls. The
        // flag is read on every ask (volatile), so a
        // flip via setAutoApproveLowRisk takes effect on
        // the very next tool call. Returning a completed
        // future with Allow + incrementing the
        // cumulative counter is the right primitive —        // the engine's ProjectPermissionPolicy treats
        // a completed Allow future the same as a
        // user-clicked Allow. The notification carries
        // the per-event detail for the desktop's
        // StatusBar badge.
        if ("low".equals(riskLevel) && methods.isAutoApproveLowRisk()) {
            methods.recordAutoApproved(tool.name(), input, question, riskLevel);
            LOG.debug("R120 auto-approved low-risk tool call: {}", tool.name());
            // ★ R481: the risk policy answered -- NOBODY was asked, so
            // the actor is the system and there is no ASK row.
            PermissionResult allow = new PermissionResult.Allow(input);
            audit(tool, input, allow, PermissionAuditLog.ACTOR_SYSTEM,
                    "auto-approved (risk=" + riskLevel + ")", null, riskLevel);
            return CompletableFuture.completedFuture(allow);
        }
        // prior round: opt-in short-circuit for HIGH risk only.
        // The R126 path auto-approved medium + high; R130 narrows
        // to high-only because the user asked for "medium risk
        // — explicit confirm". Medium is now always asked (with
        // a configurable timeout, see below), so an unattended
        // headless driver still gets a confirmation prompt for
        // the things humans care about (writes, edits, npm
        // install) while the boilerplate (high-risk reads of
        // internal state) auto-approves. Driven by
        // AETHERCODE_AUTO_APPROVE_ALL=1 at startup or the
        // renderer's setAutoApproveMediumHigh RPC toggle.
        // Critical risk is NEVER auto-approved (rm -rf, sudo,
        // mkfs, dd — still asks). The autoApprovedElevatedCount
        // counter is split (low vs elevated) so a StatusBar
        // badge can colour-code the two.
        // re-expand auto-approve to cover BOTH medium and
        // high risk. The R130 narrowing (high-only) meant
        // file_write and file_edit ALWAYS required manual
        // confirmation, even when the user had explicitly toggled
        // the "auto-allow" switch in the StatusBar. End-to-end
        // test (probe-test.py, 2026-09-01) showed:
        //   setAutoApproveMediumHigh(true) returns ok
        //   file_write still asks permission (5min timeout)
        //   model gets "DO NOT retry" but retries anyway
        //   file never gets written
        // The user was rightly frustrated. R183 restores the
        // R126 behaviour for the auto-allow flag: a single toggle
        // covers medium + high (but critical risk is NEVER
        // auto-approved; rm -rf / sudo / mkfs / dd still ask).
        if (("medium".equals(riskLevel) || "high".equals(riskLevel))
                && methods.isAutoApproveMediumHigh()
                && !methods.isAskMode()) {
            // R277 (2026-09-16): the previous round unconditionally
            // short-circuited medium/high when autoApproveMediumHigh
            // was true. The user picked "主动询问" (= ASK_BEFORE_TOOL /
            // DEFAULT / PLAN) from the dropdown but every tool call
            // still went through without confirmation — the flag had
            // silently overridden the mode. The fix: respect the
            // explicit-ask mode as the source of truth. The flag
            // still wins in BYPASS_PERMISSIONS / ACCEPT_EDITS so the
            // batch-workflow safety net (R268d) stays intact.
            methods.recordAutoApproved(tool.name(), input, question, riskLevel);
            LOG.debug("R277 auto-approved {} tool call (mode={}, flag=true)", riskLevel, methods.currentPermissionModeName());
            // ★ R481: same as the low-risk branch -- the risk policy
            // answered, not a human.
            PermissionResult allow = new PermissionResult.Allow(input);
            audit(tool, input, allow, PermissionAuditLog.ACTOR_SYSTEM,
                    "auto-approved (risk=" + riskLevel + ")", null, riskLevel);
            return CompletableFuture.completedFuture(allow);
        }
        // R444: the EXPLANATION. The rule table says which rules fired
        // for this call and which categories they emitted — so the user
        // can be told WHY they are being asked, instead of a bare
        // "risk: high".
        //
        // ★ IT IS COMPUTED HERE, NOT AT THE TOP ★ the two auto-approve
        // short-circuits above return without asking anybody, so for
        // those calls there is no payload and nothing to explain.
        // ★ R477: the categorisation.  The policy hands one down when
        // it had to compute one (a category rule exists); otherwise
        // this method asks the ONE rule table for it -- so the call is
        // categorised exactly once either way.
        CategoryResult cat = categorization != null
                ? categorization
                : CategoryMatcher.categorize(tool.name(), input);
        RiskExplanation why = RiskExplanation.of(cat);
        // ★ R477: THE CONSENT MATRIX ★ the daemon OWNS the answers.
        // It publishes them in the ask's payload and the client picks
        // one by index.  Before R477 the matrix was code with NO
        // production caller: every renderer kept its own list of the
        // same answers, and the two lists had already drifted (the
        // desktop had eight hard-coded labels, the TUI a key map of
        // its own).
        // ★ R493: A PLAN REVIEW PUBLISHES THE PLAN'S OWN ANSWERS ★ the
        // ten consent answers are about a tool rule ("may this call
        // happen, and from now on?"); a plan review asks "is this the
        // plan you want?".  The tool says whether the call proposes a
        // plan, so the daemon does not have to know the plan tool's
        // name.
        List<ConsentOption> options = tool.isPlanProposal(input)
                ? PlanOptionMatrix.build()
                : ConsentOptionMatrix.build(cat, projectId);
        CompletableFuture<PermissionDecision> fut = methods.askPermissionWithConsentOptions(
                "n/a", // runId is not threaded into the prompter API yet; TUI can correlate via tool+input
                tool.name(),
                input,
                question,
                riskLevel,
                // R388m: publish the deadline so the client counts down on
                // the SAME clock this prompter will enforce. Without it the
                // client guesses, and a guess that is too short denies a
                // call the user was about to approve.
                //
                // ★ askPermissionWithExplanation — A WRAPPER, NOT
                // askPermission(..., timeoutMs) ★ the latter is a
                // DIFFERENT overload, and every test stub overrides the
                // FIVE-argument askPermission. Calling the overload
                // directly meant the stubs were never reached, the ask
                // went unanswered, and the tests saw a TIMEOUT instead
                // of the contract.
                // (R444 added the wrapper; it delegates to the deadline
                // wrapper, which delegates to the overridable method.)
                timeoutMs,
                // R444: and the rule table's verdict, so the payload can
                // say WHY the user is being asked.
                why,
                // R477: and the answers the user may pick.
                options);
        // ★ R481: THE ASK EVENT IS A ROW OF ITS OWN ★ the human is
        // being asked right now, and that is a fact worth keeping even
        // when the answer never comes (a timeout writes a DENY row after
        // this one).  Without it, "was the user asked?" could only be
        // inferred from the absence of a row -- and an auto-approval
        // leaves no row either, so the two would be indistinguishable.
        audit(tool, input, new PermissionResult.Ask(question),
                PermissionAuditLog.ACTOR_SYSTEM, question, null, riskLevel);
        // ★ R481: WHO ANSWERED ★ a timeout is not a user's decision --
        // the SYSTEM denied it.  This flag tells the two apart.
        java.util.concurrent.atomic.AtomicBoolean answeredByUser =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        return fut
                .thenApply(decision -> {
                    answeredByUser.set(true);
                    return decision;
                })
                .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .exceptionally(ex -> {
                    // the previous version built the reason as
                    // `"timeout: " + ex.getMessage()`, but Java's
                    // TimeoutException#getMessage() returns null, so
                    // the model received `content: "timeout: null"` —
                    // a useless string the model couldn't act on. The
                    // model then re-emitted the same tool call, which
                    // timed out again, and the engine looped forever
                    // (loopStops=0, errorRate=0.89, turnsCompleted=0).
                    //
                    // Now we surface: (a) the actual timeout
                    // duration, (b) a clear "STOP retrying" hint that
                    // names the tool, and (c) the underlying cause when
                    // it's a real failure (not a timeout).
                    String reason;
                    if (ex instanceof java.util.concurrent.TimeoutException) {
                        reason = "permission ask for '" + tool.name()
                                + "' timed out after " + (timeoutMs / 1000) + "s with no user response. "
                                + "DO NOT retry this tool call — the user is not at the keyboard. "
                                + "Either: (1) tell the user what you wanted to do and let them re-run, "
                                + "or (2) pick a different tool / approach that does not require permission.";
                    } else {
                        reason = "permission ask for '" + tool.name()
                                + "' failed: " + ex.getClass().getSimpleName()
                                + (ex.getMessage() == null ? "" : ": " + ex.getMessage())
                                + ". STOP retrying and surface the issue to the user.";
                    }
                    LOG.warn("permission ask for {} timed out / failed: {} -> {}",
                            tool.name(), ex.getMessage(), reason);
                    return new PermissionDecision(AetherCodeMethods.DECISION_DENY, reason);
                })
                .thenApply(decision -> {
                    if (decision.isAllow()) {
                        // R388l: the approval branch used to DROP the
                        // reason. A user who wrote "yes, but write to /tmp
                        // first" would have had their comment reach the
                        // daemon and then evaporate — the silent-degradation
                        // shape. The reason now rides along as the note and
                        // is appended to the tool_result, so the model reads
                        // the comment on the same turn it reads the output.
                        PermissionResult allow = new PermissionResult.Allow(input, decision.comment());
                        // ★ R481: the human's own words are the reason.
                        String comment = decision.comment();
                        audit(tool, input, allow, PermissionAuditLog.ACTOR_USER,
                                comment == null || comment.isBlank() ? "user approved" : comment,
                                decision.rememberedScope(), riskLevel);
                        return allow;
                    }
                    // R388l: on the deny branch the message the model sees
                    // IS the reason, so a user comment must not be buried
                    // behind boilerplate. When the client sent a comment we
                    // put it FIRST — the model reads "user said: <comment>"
                    // as the headline and the mechanical reason after it.
                    String comment = decision.comment();
                    String reason = decision.reason();
                    PermissionResult deny;
                    String auditReason;
                    if (tool.isPlanProposal(input)) {
                        // ★ R493: A REJECTED PLAN TELLS THE MODEL WHAT TO
                        // DO NEXT ★ the generic wording ("user said: ...")
                        // leaves the model with a refusal and no next
                        // step, and a model that does not know what to do
                        // re-proposes the same plan.  The sentence is
                        // owned by ONE place (core's PlanReview), which
                        // the ACP path quotes too.
                        String message = PlanReview.rejectionMessage(tool.name(), comment);
                        deny = PermissionResult.Deny.of(message);
                        auditReason = message;
                    } else if (comment == null || comment.isBlank()) {
                        deny = PermissionResult.Deny.of(reason);
                        auditReason = reason;
                    } else {
                        auditReason = "user said: " + comment + " (denied by client: " + reason + ")";
                        deny = PermissionResult.Deny.of(auditReason);
                    }
                    // ★ R481: a timeout never reached a human, so the
                    // actor is the system -- writing "user" there would
                    // put a decision nobody made into the audit trail.
                    audit(tool, input, deny,
                            answeredByUser.get()
                                    ? PermissionAuditLog.ACTOR_USER
                                    : PermissionAuditLog.ACTOR_SYSTEM,
                            auditReason, decision.rememberedScope(), riskLevel);
                    return deny;
                });
    }

    /**
     * ★ R481: LEAVE A TRACE OF THE DECISION ★ the prompter owns the
     * audit of what it decided, because only down here is it known WHO
     * produced the verdict -- a human who answered, or the risk policy
     * that answered on its own.
     *
     * <p>★ R492: A ROW THAT REMEMBERS NOTHING ★ the decision the
     * prompter receives carries the scope the answer took effect at, so
     * a row can say whether the ALLOW was a one-off or a standing
     * permission.  The rows this prompter writes on its own (the
     * auto-approvals, the ask itself) remember nothing -- hence the
     * null scope.
     *
     * <p>Best-effort by design: an audit failure must never change or
     * break a permission decision.
     */
    private void audit(Tool tool, Map<String, Object> input, PermissionResult result,
                       String actor, String reason) {
        audit(tool, input, result, actor, reason, null, null);
    }

    /**
     * ★ R492: THE ROW, WITH WHAT IT REMEMBERS ★
     *
     * @param scope     the scope the decision remembered at, or null
     * @param riskLevel the level the call was classified as, or null
     */
    private void audit(Tool tool, Map<String, Object> input, PermissionResult result,
                       String actor, String reason, String scope, String riskLevel) {
        PermissionAuditLog log = PermissionAuditLog.current();
        if (log == null) return;
        try {
            log.record(tool == null ? null : tool.name(), result, actor, reason,
                    scope, riskLevel, input);
        } catch (RuntimeException e) {
            LOG.warn("permission audit: record failed: {}", e.toString());
        }
    }

    // R470 / B48: the risk level used to be computed HERE, in the
    // protocol module, while the permission vocabulary (`Risk`,
    // `RiskCategorizer`, `Rule`) lived in the permission module --
    // two modules, two vocabularies.  The level now has ONE owner:
    // `org.aethercode.permission.categorize.ToolRisk`.
}
