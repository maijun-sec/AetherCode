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

package org.aethercode.engine.springai;

import org.aethercode.core.app.AppState;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.function.FunctionCallback;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R483: the spring-ai adapter is a TOOL-EXECUTION path, so it asks the
 * permission policy before it runs a tool.
 *
 * <p>★ WHY THIS TEST EXISTS ★ the gap register's row 6 said the adapter
 * "bypasses the permission check", and a re-read found the premise gone:
 * {@code SpringAiChatClient} sets {@code proxyToolCalls(true)}, so
 * spring-ai reports the model's tool-call request instead of executing
 * it, and the engine's {@code StreamingToolExecutor} owns the execution
 * (it asks the policy first). What was left was a genuine seam: the
 * adapter is the SECOND execution path — the one that runs if the proxy
 * switch is ever turned off — and it ran the tool with nobody's
 * permission, and it never consulted the tool's own
 * {@code checkPermissions} either.
 *
 * <p>★ THE JUDGEMENT IS BEHAVIOURAL ★ the pin is "the tool did not run",
 * not "a method was called": inject a deny-all policy and assert the
 * tool never executed.
 *
 * <p>★ THE SESSION ID IS PART OF THE GATE ★ the permission policy keys
 * its skip-confirmation registry by {@code ctx.sessionId()}, so a
 * context carrying a literal would file the skip rounds under a session
 * that does not exist.
 */
class ToolAdapterPermissionR483Test {

    /** A tool that remembers whether it ran and what it was handed. */
    private static final class RecordingTool implements Tool {
        final AtomicBoolean ran = new AtomicBoolean(false);
        final AtomicReference<Map<String, Object>> seenInput = new AtomicReference<>();
        private final PermissionResult ownVerdict;
        private final String output;

        RecordingTool(PermissionResult ownVerdict, String output) {
            this.ownVerdict = ownVerdict;
            this.output = output;
        }

        @Override public String name() { return "recording_tool"; }
        @Override public String description() { return "records whether it ran"; }
        @Override public Map<String, Object> inputSchema() { return Map.of(); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(ownVerdict);
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            ran.set(true);
            seenInput.set(input);
            return CompletableFuture.completedFuture(new ToolResult(output));
        }
    }

    private static RecordingTool allowingTool() {
        return new RecordingTool(new PermissionResult.Allow(Map.of()), "done");
    }

    @Test
    void aDeniedCallNeverRunsTheTool() {
        RecordingTool tool = allowingTool();
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, PermissionPolicy::denyAll);

        String out = cb.call("{}");

        assertThat(tool.ran).as("the tool must not run when the policy denies").isFalse();
        assertThat(out).startsWith("ERROR:").contains("permission denied");
    }

    @Test
    void anAskFailsClosed() {
        RecordingTool tool = allowingTool();
        PermissionPolicy asks = (t, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Ask("may I?"));
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, () -> asks);

        String out = cb.call("{}");

        assertThat(tool.ran).as("this path cannot put a question in front of the user").isFalse();
        assertThat(out).contains("permission required").contains("may I?");
    }

    @Test
    void anAllowedCallRunsTheTool() {
        RecordingTool tool = allowingTool();
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, PermissionPolicy::allowAll);

        String out = cb.call("{}");

        assertThat(tool.ran).isTrue();
        assertThat(out).isEqualTo("done");
    }

    @Test
    void withoutAPolicyTheToolsOwnCheckStillGates() {
        RecordingTool tool = new RecordingTool(PermissionResult.Deny.of("the tool says no"), "done");
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, null);

        String out = cb.call("{}");

        assertThat(tool.ran).as("the tool's own check must not be skipped").isFalse();
        assertThat(out).contains("permission denied");
    }

    @Test
    void anAllowMayRewriteTheInput() {
        RecordingTool tool = allowingTool();
        Map<String, Object> rewritten = Map.of("path", "/tmp/rewritten");
        PermissionPolicy rewriting = (t, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(rewritten));
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, () -> rewriting);

        cb.call("{\"path\":\"/etc/passwd\"}");

        assertThat(tool.seenInput.get()).isEqualTo(rewritten);
    }

    @Test
    void thePolicyIsReadAtCallTimeNotAtAdaptTime() {
        RecordingTool tool = allowingTool();
        AtomicReference<PermissionPolicy> live = new AtomicReference<>(PermissionPolicy.denyAll());
        FunctionCallback cb = ToolAdapter.adapt(tool, null, null, null, live::get);

        // the engine swaps its policy when the user changes the mode; the
        // adapter must judge by the policy that is live NOW.
        live.set(PermissionPolicy.allowAll());
        String out = cb.call("{}");

        assertThat(tool.ran).as("a captured policy would keep judging by the old one").isTrue();
        assertThat(out).isEqualTo("done");
    }

    @Test
    void theCallContextCarriesTheRealSessionId() {
        RecordingTool tool = allowingTool();
        AppState appState = new AppState("sess-42", Path.of("."));
        AtomicReference<String> seenSession = new AtomicReference<>();
        PermissionPolicy watching = (t, input, ctx) -> {
            seenSession.set(ctx.sessionId());
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        FunctionCallback cb = ToolAdapter.adapt(tool, appState, null, null, () -> watching);

        cb.call("{}");

        assertThat(seenSession.get())
                .as("the policy keys its skip registry by ctx.sessionId()")
                .isEqualTo("sess-42");
    }
}
