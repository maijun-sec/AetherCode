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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.app.AppState;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.support.JavaSourceScanner;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419x: the eval run gets a CONFINED tool pool, not an empty one.
 *
 * <p>★ WHAT WAS WRONG ★ R419u gave the eval engine no tools at all.
 * That was a defensible safety boundary, but it made the evaluation
 * hollow: the trace was empty, every trace-based check answered
 * {@code no_signal}, and {@code files_were_moved} could never be
 * checked at all — the runner executed nothing, so it could not see a
 * file move.
 *
 * <p>★ WHAT IS PINNED HERE ★
 *
 * <ul>
 *   <li>the run gets tools, and they are the allowlisted ones;</li>
 *   <li>the shell is NOT among them — a shell escapes any path rule
 *       by running a program, so a sandbox that offers {@code bash}
 *       offers nothing;</li>
 *   <li>a path outside the sandbox is DENIED, and a relative path is
 *       REWRITTEN into the sandbox (checking alone is not enough: the
 *       tool resolves a relative path against its own base);</li>
 *   <li>the user's {@code AETHERCODE_ALLOW_ANY_PATH} escape hatch does
 *       NOT open the sandbox — an eval run is not a user;</li>
 *   <li>the trace is no longer empty, and a file the run wrote is
 *       OBSERVABLE, so {@code files_were_moved} can be satisfied;</li>
 *   <li>two runs do not share a sandbox, and the sandbox is deleted
 *       when the run ends.</li>
 * </ul>
 */
class EvalSandboxR419xTest {

    // ------------------------------------------------------------------
    // the boundary
    // ------------------------------------------------------------------

    @Test
    void onlyTheAllowlistedToolsSurviveTheNarrowing() throws Exception {
        EvalSandbox sandbox = EvalSandbox.create("narrow", null);
        try {
            List<Tool> narrowed = sandbox.narrow(List.of(
                    new FakeTool("file_write"), new FakeTool("file_read"),
                    new FakeTool("bash"), new FakeTool("web_fetch"),
                    new FakeTool("AgentTool")));

            assertThat(narrowed.stream().map(Tool::name).toList())
                    .as("the shell and the network tools must not reach the model: "
                            + "a shell escapes any path rule by running a program")
                    .containsExactlyInAnyOrder("file_write", "file_read");
        } finally {
            sandbox.close();
        }
    }

    @Test
    void aPathOutsideTheSandboxIsDenied() throws Exception {
        EvalSandbox sandbox = EvalSandbox.create("deny", null);
        try {
            PermissionPolicy policy = sandbox.policy();

            assertThat(policy.check(new FakeTool("file_write"),
                    Map.of("file_path", "C:/Windows/System32/evil.txt"), null).join())
                    .as("an absolute path outside the sandbox must be denied")
                    .isInstanceOf(PermissionResult.Deny.class);
            assertThat(policy.check(new FakeTool("file_write"),
                    Map.of("file_path", "../../escape.txt"), null).join())
                    .as("a relative path that climbs out must be denied")
                    .isInstanceOf(PermissionResult.Deny.class);
            assertThat(policy.check(new FakeTool("grep"),
                    Map.of("pattern", "x", "base_dir", ".."), null).join())
                    .as("a base_dir outside the sandbox must be denied")
                    .isInstanceOf(PermissionResult.Deny.class);
        } finally {
            sandbox.close();
        }
    }

    @Test
    void aToolOutsideTheAllowlistIsDenied() throws Exception {
        EvalSandbox sandbox = EvalSandbox.create("tool-deny", null);
        try {
            PermissionResult r = sandbox.policy().check(
                    new FakeTool("bash"), Map.of("command", "rm -rf /"), null).join();

            assertThat(r).isInstanceOf(PermissionResult.Deny.class);
            assertThat(((PermissionResult.Deny) r).message())
                    .contains("not available inside an eval sandbox");
        } finally {
            sandbox.close();
        }
    }

    @Test
    void aRelativePathIsRewrittenIntoTheSandbox() throws Exception {
        EvalSandbox sandbox = EvalSandbox.create("rewrite", null);
        try {
            PermissionResult r = sandbox.policy().check(
                    new FakeTool("file_write"),
                    Map.of("file_path", "notes/report.md"), null).join();

            assertThat(r).isInstanceOf(PermissionResult.Allow.class);
            String rewritten = (String) ((PermissionResult.Allow) r).updatedInput().get("file_path");
            assertThat(rewritten)
                    .as("the path must be REWRITTEN, not merely checked: the tool "
                            + "resolves a relative path against its own base, so a "
                            + "check alone would approve a write somewhere else")
                    .isEqualTo(sandbox.root().resolve("notes/report.md").toString());
        } finally {
            sandbox.close();
        }
    }

    /**
     * ★ THE ESCAPE HATCH MUST NOT OPEN THE SANDBOX ★ the product's own
     * boundary honours {@code AETHERCODE_ALLOW_ANY_PATH=1} — and this
     * very machine has it set at the USER level, so a sandbox that
     * delegated to that rule would be wide open here while looking
     * closed on a clean CI box.
     *
     * <p>★ WHY IT IS A SOURCE PIN ★ the variable is an ENVIRONMENT
     * variable: a unit test cannot flip it, so a behavioural test
     * would be vacuous on a machine that does not set it (and would
     * pass for the wrong reason on one that does). The pin reads the
     * source instead: the sandbox must not consult the escape hatch
     * at all.
     */
    @Test
    void theSandboxDoesNotDelegateToTheUsersEscapeHatch() throws Exception {
        Path src = Path.of("src", "main", "java", "org", "aethercode", "core",
                "eval", "EvalSandbox.java");
        assertThat(Files.exists(src))
                .as("the gate must read the REAL source — if it found nothing "
                        + "because it looked in the wrong place, it would pass vacuously")
                .isTrue();

        String code = JavaSourceScanner.codeOnly(Files.readString(src, StandardCharsets.UTF_8));

        assertThat(code)
                .as("the eval sandbox must not consult AETHERCODE_ALLOW_ANY_PATH: "
                        + "an eval run is not a user, and the daemon exposes the eval "
                        + "RPC to whoever can reach it")
                .doesNotContain("allowAnyPath")
                .doesNotContain("ALLOW_ANY_PATH")
                .doesNotContain("isInsideSession");
    }

    @Test
    void twoRunsDoNotShareASandbox() throws Exception {
        EvalSandbox a = EvalSandbox.create("same-key", null);
        EvalSandbox b = EvalSandbox.create("same-key", null);
        try {
            assertThat(a.root())
                    .as("two runs must not share a directory: the second run would "
                            + "see the first run's files")
                    .isNotEqualTo(b.root());
        } finally {
            a.close();
            b.close();
        }
    }

    // ------------------------------------------------------------------
    // end to end: the run really does call tools, inside the sandbox
    // ------------------------------------------------------------------

    @Test
    void theRunCallsToolsAndTheFileLandsInTheSandbox() {
        ToolCallingClient client = new ToolCallingClient(
                "file_write", Map.of("file_path", "out/answer.txt", "content", "42"));
        FakeTool writeTool = new FakeTool("file_write");

        EvalResult r = AgentRunner.builder()
                .engine(engineWith(client))
                .toolPool(List.of(writeTool, new FakeTool("bash")))
                .build()
                .run(filesWereMovedRequest(), 0, 5.0, 60_000L);

        assertThat(r.trace)
                .as("the trace was empty because the run executed no tools — the "
                        + "whole point of the sandbox is that it now executes some")
                .isNotEmpty();
        assertThat(r.trace.get(0)).containsEntry("name", "file_write");

        @SuppressWarnings("unchecked")
        List<String> files = (List<String>) r.metadata.get("sandbox_files");
        assertThat(files)
                .as("the file the run wrote must be observable — this is what a "
                        + "files_were_moved check looks at")
                .contains("out/answer.txt");

        assertThat(r.passed)
                .as("files_were_moved must now be OBSERVABLE and satisfied")
                .isTrue();
        assertThat(r.metadata).containsEntry("verdict", "deterministic");
    }

    @Test
    void theModelNeverSeesAToolTheSandboxWouldRefuse() {
        ToolCallingClient client = new ToolCallingClient(
                "file_write", Map.of("file_path", "out/answer.txt", "content", "42"));

        AgentRunner.builder()
                .engine(engineWith(client))
                .toolPool(List.of(new FakeTool("file_write"), new FakeTool("bash")))
                .build()
                .run(filesWereMovedRequest(), 0, 5.0, 60_000L);

        assertThat(client.toolsSeen.get())
                .as("a tool the model can see but cannot call is one it will try and "
                        + "fail to call — every attempt is a wasted turn and a trace "
                        + "entry that looks like a model error")
                .extracting(Tool::name)
                .containsExactly("file_write");
    }

    @Test
    void theSandboxIsDeletedWhenTheRunEnds() {
        ToolCallingClient client = new ToolCallingClient(
                "file_write", Map.of("file_path", "out/answer.txt", "content", "42"));

        EvalResult r = AgentRunner.builder()
                .engine(engineWith(client))
                .toolPool(List.of(new FakeTool("file_write")))
                .build()
                .run(filesWereMovedRequest(), 0, 5.0, 60_000L);

        String root = (String) r.metadata.get("sandbox_root");
        assertThat(root).isNotNull();
        assertThat(Files.exists(Path.of(root)))
                .as("the sandbox must not survive the run; what it held is in the "
                        + "result's metadata")
                .isFalse();
    }

    // ------------------------------------------------------------------
    // the check that could not be checked before
    // ------------------------------------------------------------------

    @Test
    void filesWereMovedIsStillNoSignalWhenItNamesNoPath() {
        // A check that names no path has nothing to look for. It must
        // NOT fall back to "trust the agent" — that is the shape R419u
        // removed, and it must stay removed.
        EvalRequest req = new EvalRequest("A1.1.1", "A1", "a test", "a description",
                "do the thing", Map.of(), List.of(),
                Map.of("checks", List.of(Map.of("id", "files_were_moved"))),
                "deterministic", List.of(), 1);

        DeterministicEvaluator.DeterministicVerdict v =
                new DeterministicEvaluator().evaluate(req, "done", List.of(),
                        Path.of("some-sandbox"));

        assertThat(v.noSignal).isEqualTo(1);
        assertThat(v.passed).isFalse();
        assertThat(v.checks.get(0).detail).contains("no path to look for");
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    private static EvalRequest filesWereMovedRequest() {
        return new EvalRequest("A1.1.1", "A1", "a test", "a description",
                "do the thing", Map.of(), List.of(),
                Map.of("checks", List.of(Map.of(
                        "id", "files_were_moved",
                        "expected", Map.of("path", "out/answer.txt")))),
                "deterministic", List.of(), 1);
    }

    private static QueryEngine engineWith(ChatClient client) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "BASE PROMPT", m -> { }, null, new CostTracker(), exec, null, null);
    }

    /**
     * A tool that records the path it was handed and writes a file
     * there — which is how the test proves the path really was
     * rewritten into the sandbox rather than merely approved.
     */
    private static final class FakeTool implements Tool {
        private final String name;

        FakeTool(String name) { this.name = name; }

        @Override public String name() { return name; }
        @Override public String description() { return "a fake tool for the sandbox test"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            Object raw = input.get("file_path");
            if (raw == null) {
                return CompletableFuture.completedFuture(ToolResult.error("file_path is required"));
            }
            try {
                Path p = Path.of(raw.toString());
                if (p.getParent() != null) Files.createDirectories(p.getParent());
                Files.writeString(p, String.valueOf(input.getOrDefault("content", "")));
                return CompletableFuture.completedFuture(ToolResult.of("wrote " + p));
            } catch (Exception e) {
                return CompletableFuture.completedFuture(
                        ToolResult.error(String.valueOf(e.getMessage())));
            }
        }
    }

    /** A client whose FIRST turn asks for a tool, whose second answers. */
    private static final class ToolCallingClient implements ChatClient {
        private final String toolName;
        private final Map<String, Object> toolInput;
        private final AtomicReference<List<Tool>> toolsSeen = new AtomicReference<>();
        private final AtomicInteger turn = new AtomicInteger();

        ToolCallingClient(String toolName, Map<String, Object> toolInput) {
            this.toolName = toolName;
            this.toolInput = toolInput;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            if (toolsSeen.get() == null) toolsSeen.set(new ArrayList<>(tools));
            List<StreamEvent> events = new ArrayList<>();
            events.add(new StreamEvent.Usage(100, 50));
            if (turn.getAndIncrement() == 0) {
                events.add(new StreamEvent.ToolUseStart("call-1", toolName, toolInput));
                events.add(new StreamEvent.RunEnd("tool_use", List.of(
                        new ContentBlock.ToolUseBlock("call-1", toolName, toolInput))));
            } else {
                events.add(new StreamEvent.TextDelta("done"));
                events.add(new StreamEvent.RunEnd("end_turn", List.of(
                        new ContentBlock.TextBlock("done"))));
            }
            return events.stream();
        }

        @Override
        public String modelId() { return "minimax"; }
    }
}
