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

import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.model.function.FunctionCallback;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * adapts our {@link Tool} to spring-ai's M6
 * {@link org.springframework.ai.model.function.FunctionCallback} so that
 * {@code OpenAiChatOptions.toolCallbacks(...)} can drive our tool pool.
 *
 * <p>Why M6's {@code FunctionCallback} and not the newer
 * {@code org.springframework.ai.tool.ToolCallback}? spring-ai 1.0.0-M6's
 * {@code OpenAiChatOptions.Builder} still uses
 * {@code toolCallbacks(List<FunctionCallback>)} — the GA
 * {@code ToolCallback} API only landed in spring-ai 1.0.0+ and is not
 * on the classpath here. When we upgrade to GA, this adapter can be
 * swapped to the new API in one place.
 *
 * <p>The wire shape is: the model emits a JSON string
 * {@code {"arg1":..., "arg2":...}} as the function call argument;
 * spring-ai invokes {@link #call(String)}; we parse it, hand it to
 * our {@code Tool.call(Map, CallContext)}, join the future, and
 * return the textual result. Errors come back as
 * {@code "ERROR: ..."} strings.
 *
 * <p>★ R483 — THE ADAPTER IS A TOOL-EXECUTION PATH, SO IT IS GATED ★
 * {@link SpringAiChatClient} registers these callbacks with
 * {@code proxyToolCalls(true)}, so in the live product spring-ai does
 * NOT execute them: it reports the model's tool-call request and the
 * engine runs the tool through {@code StreamingToolExecutor}, which
 * asks the permission policy first. This adapter is therefore the
 * SECOND execution path — the one that runs if the proxy switch is
 * ever turned off — and it used to run the tool with nobody's
 * permission. It now asks the same policy the executor asks (see
 * {@link #adapt(Tool, org.aethercode.core.app.AppState,
 * org.aethercode.core.llm.ChatClient,
 * org.aethercode.core.agent.Subagent.SubagentEngine, Supplier)}).
 */
public final class ToolAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(ToolAdapter.class);
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private ToolAdapter() {}

    /** Wrap one of our {@link Tool}s as a spring-ai M6 {@link FunctionCallback}.
     *  Use this overload when the call site has no {@link
     *  org.aethercode.core.app.AppState} handy (e.g. unit tests). */
    public static FunctionCallback adapt(Tool tool) {
        return adapt(tool, null);
    }

    /** Wrap one of our {@link Tool}s as a spring-ai M6 {@link FunctionCallback},
     *  passing the optional {@code appState} through the {@link Tool.CallContext}
     *  extras so tools that need to publish session state (e.g. {@code TodoWriteTool}
     *  updating the in-session todo list) can find it. */
    public static FunctionCallback adapt(Tool tool,
                                          org.aethercode.core.app.AppState appState) {
        return adapt(tool, appState, null);
    }

    /** same as {@link #adapt(Tool, AppState)} but also stashes
     *  the chat client so tools like {@code AgentTool} can spawn subagents
     *  from inside the spring-ai tool loop. */
    public static FunctionCallback adapt(Tool tool,
                                          org.aethercode.core.app.AppState appState,
                                          org.aethercode.core.llm.ChatClient chatClient) {
        return adapt(tool, appState, chatClient, null);
    }

    /** full-fat overload that also stashes the {@code SubagentEngine}
     *  (the {@code AetherCodeEngine} implements this interface) so
     *  multi-step {@code AgentTool} invocations can re-enter the full
     *  engine loop for recursive subagents. The {@code subagentEngine}
     *  extra is optional — when absent, AgentTool falls back to its
     *  prior round single-shot path.
     *
     *  <p>★ R483: this overload runs the tool WITHOUT asking anybody.
     *  {@link SpringAiChatClient} sets {@code proxyToolCalls(true)}, so
     *  spring-ai never calls this callback and the live execution
     *  authority is the engine's {@code StreamingToolExecutor} (which
     *  asks the permission policy first). Use
     *  {@link #adapt(Tool, org.aethercode.core.app.AppState,
     *  org.aethercode.core.llm.ChatClient,
     *  org.aethercode.core.agent.Subagent.SubagentEngine, Supplier)}
     *  instead: it gates the call on the same policy. */
    public static FunctionCallback adapt(Tool tool,
                                          org.aethercode.core.app.AppState appState,
                                          org.aethercode.core.llm.ChatClient chatClient,
                                          org.aethercode.core.agent.Subagent.SubagentEngine subagentEngine) {
        return adapt(tool, appState, chatClient, subagentEngine, null);
    }

    /** ★ R483: the overload that GATES the call ★
     *
     *  <p>{@code policySupplier} hands over the LIVE permission policy
     *  (a supplier, not a snapshot: the engine swaps its policy when the
     *  user changes the mode, and a captured reference would keep
     *  judging by the policy that was current at adapt time).
     *
     *  <p>The shape of the gate is the one the engine's
     *  {@code StreamingToolExecutor} uses, so a tool call is judged the
     *  same way whichever path executes it:
     *
     *  <ol>
     *    <li>the policy is asked first; a policy that took no position
     *        (or threw) falls through to the tool's own
     *        {@code checkPermissions};</li>
     *    <li>a {@code Deny} stops the call and says why;</li>
     *    <li>an {@code Ask} stops the call too — this path cannot put a
     *        question in front of the user, so it fails closed;</li>
     *    <li>an {@code Allow} may rewrite the input, and the rewritten
     *        input is what the tool receives.</li>
     *  </ol>
     */
    public static FunctionCallback adapt(Tool tool,
                                          org.aethercode.core.app.AppState appState,
                                          org.aethercode.core.llm.ChatClient chatClient,
                                          org.aethercode.core.agent.Subagent.SubagentEngine subagentEngine,
                                          Supplier<PermissionPolicy> policySupplier) {
        String name = tool.name();
        String description = tool.description() == null ? "" : tool.description();
        String inputSchema = schemaString(tool.inputSchema());
        return new FunctionCallback() {
            @Override
            public String getName() { return name; }

            @Override
            public String getDescription() { return description; }

            @Override
            public String getInputTypeSchema() { return inputSchema; }

            @Override
            public String call(String toolInput) {
                Map<String, Object> args = parseJsonArgs(toolInput);
                // pass the AppState through the CallContext extras so
                // TodoWriteTool (and friends) can publish to it. prior round: also
                // pass the chat client so AgentTool can spawn subagents.
                // pass the SubagentEngine too so AgentTool can
                // spawn a multi-step subagent that itself can call tools.
                // Use a ConcurrentHashMap to match the engine's CallContext shape.
                java.util.Map<String, Object> extras = new java.util.concurrent.ConcurrentHashMap<>();
                if (appState != null) extras.put("app_state", appState);
                if (chatClient != null) extras.put("chat_client", chatClient);
                if (subagentEngine != null) extras.put("subagent_engine", subagentEngine);
                // ★ R483: the CallContext carries the REAL session id ★ the
                // engine's StreamingToolExecutor builds its context from
                // appState.sessionId(), and the permission policy keys its
                // skip-confirmation registry by ctx.sessionId() ⇒ a literal
                // here would file the skip rounds under a session that does
                // not exist.
                String sessionId = appState == null ? "spring-ai" : appState.sessionId();
                Tool.CallContext ctx = new Tool.CallContext(sessionId, null, extras);
                // ★ R483: the permission gate ★ the same shape the engine's
                // StreamingToolExecutor uses, so a tool call is judged the
                // same way whichever path executes it: the policy first,
                // then the tool's own check when the policy took no
                // position (a policy that threw counts as no position).
                PermissionResult pr = null;
                PermissionPolicy policy = policySupplier == null ? null : policySupplier.get();
                if (policy != null) {
                    try {
                        pr = policy.check(tool, args, ctx).get();
                    } catch (Exception e) {
                        LOG.warn("permission check threw for {}: {}", name, e.toString());
                        pr = null;
                    }
                }
                if (pr == null) {
                    try {
                        pr = tool.checkPermissions(args, ctx).get();
                    } catch (Exception e) {
                        return "ERROR: permission check failed: "
                                + e.getClass().getSimpleName() + ": " + e.getMessage();
                    }
                }
                if (pr instanceof PermissionResult.Deny d) {
                    return "ERROR: permission denied: " + d.message();
                }
                if (pr instanceof PermissionResult.Ask a) {
                    // this path cannot put a question in front of the user,
                    // so an ASK fails closed.
                    return "ERROR: permission required: " + a.question();
                }
                if (pr instanceof PermissionResult.Allow allow) {
                    args = allow.updatedInput();
                }
                try {
                    Tool.ToolResult result;
                    CompletableFuture<Tool.ToolResult> fut = tool.call(args, ctx);
                    result = fut == null ? null : fut.join();
                    if (result == null) {
                        return "ERROR: tool returned null result";
                    }
                    if (result.isError()) {
                        return "ERROR: " + String.valueOf(result.output());
                    }
                    Object out = result.output();
                    return out == null ? "" : out.toString();
                } catch (Throwable t) {
                    // surface the cause class + message, not just the
                    // message — many tools throw a CompletionException wrapping
                    // a real checked exception; the wrapper's getMessage() is
                    // usually less useful than the cause's getClass().
                    Throwable cause = t.getCause() == null ? t : t.getCause();
                    LOG.warn("tool {} failed: {}: {}", name, cause.getClass().getSimpleName(), cause.getMessage());
                    return "ERROR: " + cause.getClass().getSimpleName() + ": " + cause.getMessage();
                }
            }
        };
    }

    private static String schemaString(Map<String, Object> schema) {
        if (schema == null || schema.isEmpty()) return "{}";
        try {
            return MAPPER.writeValueAsString(schema);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static Map<String, Object> parseJsonArgs(String s) {
        if (s == null || s.isBlank()) return Map.of();
        try {
            return MAPPER.readValue(s,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
