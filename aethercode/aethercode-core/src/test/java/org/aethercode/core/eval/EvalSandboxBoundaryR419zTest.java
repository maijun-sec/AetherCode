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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.support.JavaSourceScanner;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419z: THE SANDBOX BOUNDARY, AS AN INVERSE INVARIANT.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ R419x built the confined sandbox and
 * pinned ONE file against the user's escape hatch
 * ({@code EvalSandboxR419xTest.theSandboxDoesNotDelegateToTheUsersEscapeHatch}).
 * One file is not the boundary. The boundary is a property of the
 * whole eval package, and it can be broken by a file that did not
 * exist when the pin was written — a new class that calls
 * {@code SessionPaths.isInsideSession}, or one that imports the tools
 * module and lets the product's own tools decide.
 *
 * <p>★ WHY AN INVERSE INVARIANT ★ Lesson 1237: "this code must NOT
 * hand-build a run_end frame" tolerates a rename AND catches the real
 * defect, where "this code must call X" only pins the spelling. The
 * same holds here: a rule that says which names the package must NOT
 * contain survives a refactor and catches the thing that matters —
 * the escape hatch coming back.
 *
 * <p>★ WHAT IS PINNED ★
 *
 * <ul>
 *   <li>no file in the eval package consults the user's
 *       {@code AETHERCODE_ALLOW_ANY_PATH} escape hatch or the
 *       session-path rule;</li>
 *   <li>no file in the eval package depends on the tools module — the
 *       boundary has to live in core, or it lives nowhere;</li>
 *   <li>the allowlist is the five file tools plus the two RUN-BOUND
 *       tools ({@code todo_write}, {@code spawn_agent}), and holds no
 *       shell and no network tool;</li>
 *   <li>★ R420e: the eval package never builds the product's
 *       delegation tool itself — the tool the model calls has to be
 *       the CALLER's instance, or the evaluation stops measuring the
 *       product and starts measuring a tool the daemon does not have;</li>
 *   <li>a caller cannot WIDEN the allowlist — the sandbox only
 *       removes;</li>
 *   <li>an allowed path is REWRITTEN into the sandbox, never merely
 *       approved.</li>
 * </ul>
 */
class EvalSandboxBoundaryR419zTest {

    /** where the eval package's production sources live. */
    private static final Path EVAL_PKG = Path.of(
            "src", "main", "java", "org", "aethercode", "core", "eval");

    // ------------------------------------------------------------------
    // the gate itself must not be vacuous
    // ------------------------------------------------------------------

    @Test
    void theGateIsLookingAtTheRealPackage() throws Exception {
        List<Path> files = JavaSourceScanner.javaFiles(EVAL_PKG);

        assertThat(files)
                .as("the gate must read the REAL sources — a gate that found "
                        + "nothing because it looked in the wrong place would pass "
                        + "vacuously, which is the most expensive kind of green")
                .isNotEmpty();
        assertThat(files)
                .as("the sandbox itself must be among the files the gate reads")
                .anyMatch(p -> p.getFileName().toString().equals("EvalSandbox.java"));
    }

    // ------------------------------------------------------------------
    // inverse invariant 1: the user's escape hatch stays out
    // ------------------------------------------------------------------

    @Test
    void noFileInTheEvalPackageConsultsTheUsersEscapeHatch() throws Exception {
        for (Path file : JavaSourceScanner.javaFiles(EVAL_PKG)) {
            String code = JavaSourceScanner.codeOnly(file);

            assertThat(code)
                    .as("%s must not consult the user's escape hatch: an eval run "
                            + "is not a user, and the daemon exposes the eval RPC to "
                            + "whoever can reach it", file.getFileName())
                    .doesNotContain("allowAnyPath")
                    .doesNotContain("ALLOW_ANY_PATH")
                    .doesNotContain("isInsideSession");
        }
    }

    // ------------------------------------------------------------------
    // inverse invariant 2: the boundary lives in core
    // ------------------------------------------------------------------

    @Test
    void noFileInTheEvalPackageDependsOnTheToolsModule() throws Exception {
        for (Path file : JavaSourceScanner.javaFiles(EVAL_PKG)) {
            String code = JavaSourceScanner.codeOnly(file);

            assertThat(code)
                    .as("%s must not reach into the tools module: the sandbox's "
                            + "boundary has to live in core, and a dependency on the "
                            + "tools module is how the boundary would move out of it",
                            file.getFileName())
                    .doesNotContain("org.aethercode.tools")
                    .doesNotContain("org.aethercode.tasks");
        }
    }

    // ------------------------------------------------------------------
    // the allowlist itself
    // ------------------------------------------------------------------

    @Test
    void theAllowlistIsTheFiveFileToolsAndTheTwoRunBoundTools() {
        Set<String> allowed = EvalSandbox.DEFAULT_ALLOWED_TOOLS;

        assertThat(allowed)
                .as("the allowlist is a contract: growing it is a decision somebody "
                        + "has to make on purpose, not something a commit may do by "
                        + "accident")
                .containsExactlyInAnyOrder(
                        "file_read", "file_write", "file_edit", "glob", "grep",
                        EvalMetricApplicability.TODO_TOOL,
                        EvalMetricApplicability.SPAWN_TOOL);

        assertThat(allowed)
                .as("a shell escapes any path rule by running a program, and the "
                        + "network tools turn the evaluation into a measurement of "
                        + "something else")
                .doesNotContain("bash", "shell", "exec", "web_fetch", "web_search",
                        "http", "AgentTool");
    }

    // ------------------------------------------------------------------
    // R420e: the two new names are safe ONLY because of the wiring
    // ------------------------------------------------------------------

    @Test
    void theEvalPackageNeverBuildsTheProductsDelegationToolItself() throws Exception {
        for (Path file : JavaSourceScanner.javaFiles(EVAL_PKG)) {
            String code = JavaSourceScanner.codeOnly(file);

            assertThat(code)
                    .as("%s must not construct the product's delegation tool ★ the "
                            + "evaluation has to measure the PRODUCT, so the tool the "
                            + "model calls must be the caller's own instance — a second "
                            + "implementation would be a second rule that can drift, "
                            + "and the evaluation would stop measuring the daemon",
                            file.getFileName())
                    .doesNotContain("AgentTool.build()")
                    .doesNotContain("new AgentTool");
        }
    }

    // ------------------------------------------------------------------
    // inverse invariant 3: a caller cannot widen it
    // ------------------------------------------------------------------

    @Test
    void aCallerCannotWidenTheAllowlist() throws Exception {
        Path root = Path.of(System.getProperty("java.io.tmpdir"),
                "aethercode-eval-widen-" + System.nanoTime());

        EvalSandbox asked = EvalSandbox.at(root, Set.of("bash", "web_fetch", "file_write"));
        try {
            assertThat(asked.allowedTools())
                    .as("the sandbox's job is to REMOVE: a caller that names a "
                            + "tool the allowlist does not have must get less, not more")
                    .containsExactly("file_write");
        } finally {
            asked.close();
        }

        EvalSandbox nothing = EvalSandbox.at(root, Set.of("bash"));
        try {
            assertThat(nothing.allowedTools())
                    .as("a request for tools the allowlist does not have leaves the "
                            + "sandbox with NO tools — not with the requested ones")
                    .isEmpty();
        } finally {
            nothing.close();
        }
    }

    @Test
    void narrowingAPoolNeverAddsATool() {
        EvalSandbox sandbox;
        try {
            sandbox = EvalSandbox.create("narrow-invariant", null);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        try {
            List<Tool> narrowed = sandbox.narrow(List.of(
                    new FakeTool("file_write"), new FakeTool("bash")));

            assertThat(narrowed.stream().map(Tool::name).toList())
                    .as("the narrowed pool is a SUBSET of what was handed in")
                    .containsExactly("file_write");
            assertThat(narrowed.stream().map(Tool::name).toList())
                    .as("and a subset of the allowlist")
                    .isSubsetOf(EvalSandbox.DEFAULT_ALLOWED_TOOLS);
        } finally {
            sandbox.close();
        }
    }

    // ------------------------------------------------------------------
    // inverse invariant 4: an allowed path is REWRITTEN
    // ------------------------------------------------------------------

    @Test
    void everyAllowedPathIsRewrittenIntoTheSandbox() throws Exception {
        EvalSandbox sandbox = EvalSandbox.create("rewrite-invariant", null);
        try {
            PermissionPolicy policy = sandbox.policy();

            PermissionResult relative = policy.check(new FakeTool("file_write"),
                    Map.of("file_path", "notes/report.md"), null).join();
            assertThat(relative).isInstanceOf(PermissionResult.Allow.class);
            String rewritten = (String) ((PermissionResult.Allow) relative)
                    .updatedInput().get("file_path");
            assertThat(rewritten)
                    .as("a relative path must come back ABSOLUTE and inside the "
                            + "sandbox: the tool resolves a relative path against its "
                            + "own base, so a check alone would approve a write "
                            + "somewhere else")
                    .isEqualTo(sandbox.root().resolve("notes/report.md").toString());

            PermissionResult absolute = policy.check(new FakeTool("file_read"),
                    Map.of("file_path", sandbox.root().resolve("in.txt").toString()),
                    null).join();
            assertThat(absolute).isInstanceOf(PermissionResult.Allow.class);
            assertThat(((PermissionResult.Allow) absolute).updatedInput().get("file_path"))
                    .isEqualTo(sandbox.root().resolve("in.txt").toString());

            PermissionResult outside = policy.check(new FakeTool("file_write"),
                    Map.of("file_path", "../../escape.txt"), null).join();
            assertThat(outside)
                    .as("a path that climbs out is denied — not rewritten")
                    .isInstanceOf(PermissionResult.Deny.class);
        } finally {
            sandbox.close();
        }
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    /** A tool that does nothing — the gate is about the policy, not the tool. */
    private static final class FakeTool implements Tool {
        private final String name;

        FakeTool(String name) { this.name = name; }

        @Override public String name() { return name; }
        @Override public String description() { return "a fake tool for the boundary gate"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }

        @Override
        public java.util.concurrent.CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    new PermissionResult.Allow(input));
        }

        @Override
        public java.util.concurrent.CompletableFuture<ToolResult> call(
                Map<String, Object> input, CallContext ctx) {
            return java.util.concurrent.CompletableFuture.completedFuture(
                    ToolResult.of("ok"));
        }
    }
}
