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

package org.aethercode.hooks;

import org.aethercode.core.app.AppState;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.tool.Tool;

import java.util.List;
import java.util.Map;

/**
 * Adapter that turns the {@link HookRegistry} into a pair of {@link StreamingToolExecutor.HookBridge}s.
 * The registry is consulted sequentially per kind; the first {@code Block} verdict
 * short-circuits the tool call.
 */
public final class Hooks {

    private Hooks() {}

    public static StreamingToolExecutor.HookBridge asPreBridge(HookRegistry registry) {
        // ★ R415: THE REFUSAL REASON REACHES THE MODEL ★ this used to
        // collapse a Block into a boolean, so the executor emitted the
        // literal "blocked by pre-hook" and the hook's own explanation —
        // the part that says what to do next — was thrown away. A hook
        // that refuses a write must be able to say WHY, or the model
        // cannot comply.
        return new StreamingToolExecutor.HookBridge() {
            @Override
            public boolean run(StreamingToolExecutor.HookBridge.Phase phase,
                               org.aethercode.core.tool.Tool tool, String id,
                               Map<String, Object> input,
                               Tool.ToolResult result,
                               org.aethercode.core.app.AppState appState) {
                StreamingToolExecutor.HookBridge.Outcome o =
                        runWithOutcome(phase, tool, id, input, result, appState);
                return o == null || o.verdict() == StreamingToolExecutor.HookBridge.Verdict.CONTINUE;
            }

            @Override
            public StreamingToolExecutor.HookBridge.Outcome runWithOutcome(
                    StreamingToolExecutor.HookBridge.Phase phase,
                    org.aethercode.core.tool.Tool tool, String id,
                    Map<String, Object> input,
                    Tool.ToolResult result,
                    org.aethercode.core.app.AppState appState) {
                if (phase != StreamingToolExecutor.HookBridge.Phase.PRE) {
                    return StreamingToolExecutor.HookBridge.Outcome.continue_();
                }
                Hook.Outcome o;
                try {
                    o = registry.runAll(Hook.Kind.PRE_TOOL_USE,
                            Hook.HookContext.forPre(appState.sessionId(), tool.name(), input)).join();
                } catch (Exception e) {
                    // ★ R419g: THE LAST FAIL-OPEN PATH ★ the registry
                    // already contains hook-level failures (a hook
                    // that threw or overran is turned into a Block
                    // there). This is the net for a BRIDGE-level
                    // failure — the chain itself could not be
                    // consulted. With the policy fail-closed, a
                    // pre-hook that cannot answer REFUSES the call
                    // rather than waving the action through.
                    if (registry.failClosed()) {
                        return StreamingToolExecutor.HookBridge.Outcome.block(
                                "the hook chain could not be consulted ("
                                        + e.getClass().getSimpleName()
                                        + ": " + e.getMessage()
                                        + ") — the call is refused (fail-closed).");
                    }
                    return StreamingToolExecutor.HookBridge.Outcome.continue_();
                }
                if (o instanceof Hook.Outcome.Block b) {
                    return StreamingToolExecutor.HookBridge.Outcome.block(b.reason());
                }
                return StreamingToolExecutor.HookBridge.Outcome.continue_();
            }
        };
    }

    public static StreamingToolExecutor.HookBridge asPostBridge(HookRegistry registry) {
        // use the new runWithOutcome seam so a hook
        // can mutate the tool's result. The default `run`
        // (boolean) method delegates to runWithOutcome, so
        // bridges that only override `run` still work.
        return new StreamingToolExecutor.HookBridge() {
            @Override
            public boolean run(StreamingToolExecutor.HookBridge.Phase phase,
                               org.aethercode.core.tool.Tool tool, String id,
                               Map<String, Object> input,
                               Tool.ToolResult result,
                               org.aethercode.core.app.AppState appState) {
                // Delegates to runWithOutcome and translates
                // back to the boolean contract. Used only by
                // legacy callers; the executor itself calls
                // runWithOutcome below.
                StreamingToolExecutor.HookBridge.Outcome o = runWithOutcome(phase, tool, id, input, result, appState);
                if (o == null) return true;
                if (o.verdict() == StreamingToolExecutor.HookBridge.Verdict.BLOCK) return false;
                return true;
            }

            @Override
            public StreamingToolExecutor.HookBridge.Outcome runWithOutcome(
                    StreamingToolExecutor.HookBridge.Phase phase,
                    org.aethercode.core.tool.Tool tool, String id,
                    Map<String, Object> input,
                    Tool.ToolResult result,
                    org.aethercode.core.app.AppState appState) {
                if (phase != StreamingToolExecutor.HookBridge.Phase.POST) {
                    return StreamingToolExecutor.HookBridge.Outcome.continue_();
                }
                Hook.Outcome o = registry.runAll(Hook.Kind.POST_TOOL_USE,
                        Hook.HookContext.forPost(appState.sessionId(), tool.name(), input, result)).join();
                if (o instanceof Hook.Outcome.Continue) {
                    return StreamingToolExecutor.HookBridge.Outcome.continue_();
                }
                if (o instanceof Hook.Outcome.ContinueWithResult cw) {
                    // each field is independently nullable.
                    // null means "keep the original". A hook that
                    // wants to mutate just isError (e.g. escalate a
                    // silent failure) does not need to also resend
                    // the text body. The "empty string means no
                    // mutation" rule from prior round is preserved — a
                    // hook that returns newOutput = "" is treated
                    // as "no body change", matching the single-arg
                    // call sites in EditErrorRecoveryHook and
                    // friends. A hook that wants to clear the body
                    // should use markError() (escalate) or
                    // markSuccess() with explicit text, not a raw
                    // empty string.
                    boolean isOutputMutated      = cw.newOutput() != null && !cw.newOutput().isEmpty();
                    boolean isIsErrorMutated     = cw.newIsError() != null;
                    boolean isAttachmentsMutated = cw.newAttachments() != null;
                    if (!isOutputMutated && !isIsErrorMutated && !isAttachmentsMutated) {
                        // Nothing to do — fall back to Continue so
                        // the executor keeps the original result
                        // untouched. This is the same fast path
                        // that the prior round implementation took when
                        // newOutput was null or empty.
                        return StreamingToolExecutor.HookBridge.Outcome.continue_();
                    }
                    Object nextOut = isOutputMutated ? cw.newOutput() : result.output();
                    List<Tool.Attachment> nextAttachments = isAttachmentsMutated
                            ? cw.newAttachments()
                            : result.attachments();
                    boolean nextIsError = isIsErrorMutated ? cw.newIsError() : result.isError();
                    Tool.ToolResult replacement = new Tool.ToolResult(
                            nextOut == null ? "" : nextOut,
                            nextAttachments == null ? List.of() : nextAttachments,
                            nextIsError);
                    return StreamingToolExecutor.HookBridge.Outcome.replace(replacement);
                }
                if (o instanceof Hook.Outcome.Block b) {
                    // ★ R415: the reason travels too.
                    return StreamingToolExecutor.HookBridge.Outcome.block(b.reason());
                }
                return StreamingToolExecutor.HookBridge.Outcome.continue_();
            }
        };
    }
}
