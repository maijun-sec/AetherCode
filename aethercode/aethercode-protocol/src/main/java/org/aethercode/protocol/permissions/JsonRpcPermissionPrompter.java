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
import org.aethercode.core.tool.Tool;
import org.aethercode.permission.ToolPermissionPrompter;
import org.aethercode.permission.categorize.RiskCategorizer;
import org.aethercode.permission.categorize.RiskExplanation;
import org.aethercode.permission.categorize.ToolCall;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.methods.AetherCodeMethods.PermissionDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

    // R444: the rule table, built ONCE. It is the engine's
    // explainability hook (T-233/T-234): which rules fired for a
    // call, and which categories they emit. The risk LEVEL the ask
    // decides on stays with `classifyRisk` below — the table's
    // verdict travels as the EXPLANATION, without a second risk
    // level (see `RiskExplanation`).
    private static final RiskCategorizer RULE_TABLE = new RiskCategorizer();

    private final AetherCodeMethods methods;
    private final long timeoutMs;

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
        this(methods, 300_000L);
    }

    public JsonRpcPermissionPrompter(AetherCodeMethods methods, long timeoutMs) {
        this.methods = methods;
        this.timeoutMs = timeoutMs;
    }

    @Override
    public CompletableFuture<PermissionResult> ask(Tool tool, Map<String, Object> input, String question) {
        if (methods == null) {
            // R388m: the daemon has NO client to ask. Nobody can approve,
            // so the reason must SAY that — and must tell the model not
            // to retry, or the model re-emits the same tool call and the
            // run loops. The wording matches the clients' contract
            // (`permissionDeadline.ts` / `nobodyCanApproveReason`) so the
            // model reads one sentence whichever path denied it.
            return CompletableFuture.completedFuture(
                    PermissionResult.Deny.of(
                            "permission denied: no one can approve the '" + tool.name()
                                    + "' call in this session. There is no JSON-RPC client connected, "
                                    + "so the ask was answered automatically with deny. "
                                    + "DO NOT retry this tool call — the answer will be the same every time. "
                                    + "Either (1) tell the user what you wanted to do so they can re-run it "
                                    + "with permission, or (2) pick a different tool or approach that does "
                                    + "not require permission."));
        }
        // classify risk so the TUI can render a danger icon.
        String riskLevel = classifyRisk(tool.name(), input);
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
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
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
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }
        // R444: the EXPLANATION. The rule table says which rules fired
        // for this call and which categories they emitted — so the user
        // can be told WHY they are being asked, instead of a bare
        // "risk: high".
        //
        // ★ IT IS COMPUTED HERE, NOT AT THE TOP ★ the two auto-approve
        // short-circuits above return without asking anybody, so for
        // those calls there is no payload and nothing to explain.
        RiskExplanation why = RiskExplanation.of(
                RULE_TABLE.categorize(new ToolCall(tool.name(), input)));
        CompletableFuture<PermissionDecision> fut = methods.askPermissionWithExplanation(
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
                why);
        return fut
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
                        return new PermissionResult.Allow(input, decision.comment());
                    }
                    // R388l: on the deny branch the message the model sees
                    // IS the reason, so a user comment must not be buried
                    // behind boilerplate. When the client sent a comment we
                    // put it FIRST — the model reads "user said: <comment>"
                    // as the headline and the mechanical reason after it.
                    String comment = decision.comment();
                    String reason = decision.reason();
                    if (comment == null || comment.isBlank()) {
                        return PermissionResult.Deny.of(reason);
                    }
                    return PermissionResult.Deny.of(
                            "user said: " + comment + " (denied by client: " + reason + ")");
                });
    }

    /**
     * Classify the risk of a tool call. Heuristic: anything that
     * touches {@code bash}, {@code file_write}, {@code file_edit},
     * {@code file_delete}, or has {@code sudo} / {@code rm -rf} in
     * its args is "high". {@code file_read} / {@code grep} / {@code glob}
     * are "low". Everything else is "medium".
     */
    static String classifyRisk(String toolName, Map<String, Object> input) {
        if (toolName == null) return "medium";
        String n = toolName.toLowerCase(java.util.Locale.ROOT);
        if (n.equals("bash") || n.equals("shell") || n.equals("exec") || n.equals("run_command")) {
            String cmd = String.valueOf(input.getOrDefault("command", ""));
            if (cmd.contains("rm -rf") || cmd.contains("sudo ") || cmd.contains("mkfs")
                    || cmd.contains("dd ") || cmd.contains(":(){:|:&};:")) {
                return "critical";
            }
            return "high";
        }
        if (n.contains("delete") || n.contains("drop") || n.contains("truncate")) return "high";
        if (n.contains("write") || n.contains("edit") || n.contains("create") || n.contains("modify")) {
            return "medium";
        }
        if (n.contains("read") || n.contains("list") || n.contains("glob") || n.contains("grep")
                || n.contains("search") || n.contains("stat") || n.contains("get")) {
            return "low";
        }
        return "medium";
    }
}