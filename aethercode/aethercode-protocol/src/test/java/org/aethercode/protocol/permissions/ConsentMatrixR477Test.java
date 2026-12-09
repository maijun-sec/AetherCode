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
import org.aethercode.permission.ProjectPermissionPolicy;
import org.aethercode.permission.Rule;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R477 -- the ten-option consent matrix has a RENDERING POINT, and the
 * answer reaches the daemon WITH ITS SCOPE.
 *
 * <h2>★ THE PROMISE THAT WAS NOT KEPT ★</h2>
 *
 * <p>The daemon has carried a consent matrix
 * ({@code org.aethercode.permission.prompt.ConsentOptionMatrix}) since
 * T-250..T-255: eight standard answers (once / session / project / user,
 * each with an allow and a deny) plus a category wildcard pair. It had
 * <em>no production caller at all</em> -- every renderer kept its own
 * list of the same answers, and the two lists had already drifted (the
 * TUI had no scope-aware deny and no wildcard pair; the desktop had no
 * user-scope deny).
 *
 * <p>And the "from now on" half of an answer never reached the runtime:
 * {@code PermissionDecision.isPersist} existed and was never read, so
 * {@code always_allow} and {@code always_deny} behaved exactly like
 * {@code allow} and {@code deny}. A client that wanted a remembered
 * answer had to send a SECOND rpc -- so the scope had to survive a
 * second hop, and the daemon and the client each had to know what
 * "remembering" meant.
 *
 * <h2>★ WHAT THIS TEST PINS ★</h2>
 *
 * <ul>
 *   <li>the ask PUBLISHES the matrix (the daemon owns the answers);</li>
 *   <li>the wildcard pair's subject is the SPECIFIC category, not the
 *       broad one ("shell.package_install", not "shell.command");</li>
 *   <li>answering with the option's INDEX answers that option;</li>
 *   <li>answering with a remembered option INSTALLS the rule -- the
 *       daemon does it, so the client does not have to send a second
 *       rpc;</li>
 *   <li>the wildcard answer installs a CATEGORY rule, and the live
 *       policy honours it (the second call does not reach the
 *       prompter).</li>
 * </ul>
 */
class ConsentMatrixR477Test {

    /** The daemon's project-scope rules file is resolved from
     *  {@code user.dir}; the test points it at a temp dir so a
     *  project-scope answer does not land in the developer's repo.
     *
     *  ★ R492: IT ALSO POINTS AT A TEMP DIR FOR EVERY TEST ★ the
     *  project-scope document is written by a "allow for this
     *  project" answer, and the OLD arrangement only redirected
     *  {@code user.dir} in the one test that needed it -- so any other
     *  test answering at project scope wrote a rule document into the
     *  WORKING DIRECTORY (the developer's checkout), and the next test
     *  in the same JVM loaded that rule and counted it as its own.
     *  ⇒ the redirect is now unconditional. */
    @TempDir
    Path userDir;

    private String savedUserDir;

    @BeforeEach
    void redirectUserDir() {
        savedUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", userDir.toAbsolutePath().toString());
    }

    @AfterEach
    void restoreUserDir() {
        if (savedUserDir != null) System.setProperty("user.dir", savedUserDir);
    }

    // --------------------------------------------------------------
    // the harness
    // --------------------------------------------------------------

    private static Tool fakeTool(String name) {
        return new Tool() {
            @Override public String name() { return name; }
            @Override public String description() { return name; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<Tool.ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
            }
        };
    }

    private static final class StubMethods extends AetherCodeMethods {
        private final List<JsonRpcNotification> out;

        StubMethods(AetherCodeEngine engine, List<JsonRpcNotification> sink) {
            super(engine, sink::add);
            this.out = sink;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> firstParams() {
            return (Map<String, Object>) out.get(0).params();
        }

        String firstRequestId() {
            return String.valueOf(firstParams().get("requestId"));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> optionList(Map<String, Object> payload) {
        Object v = payload.get("options");
        assertThat(v).as("the ask must publish the consent matrix").isNotNull();
        return (List<Map<String, Object>>) v;
    }

    private static Map<String, Object> optionAt(Map<String, Object> payload, int index) {
        for (Map<String, Object> o : optionList(payload)) {
            if (Integer.valueOf(index).equals(o.get("index"))) return o;
        }
        throw new AssertionError("no option with index " + index + " in " + optionList(payload));
    }

    // --------------------------------------------------------------
    // 1. the daemon publishes the matrix
    // --------------------------------------------------------------

    @Test
    void theAsk_publishesTheConsentMatrix(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        // no rule fires for this command => no category => no wildcard
        // pair => EIGHT options.
        prompter.ask(fakeTool("bash"), Map.of("command", "hello world"), "really?");

        List<Map<String, Object>> options = optionList(methods.firstParams());
        assertThat(options).as("the standard matrix is eight options long").hasSize(8);
        assertThat(options.get(0))
                .containsEntry("index", 1)
                .containsEntry("kind", "once")
                .containsEntry("decision", "allow")
                .containsEntry("scope", "session");
        assertThat(options.get(1))
                .containsEntry("index", 2)
                .containsEntry("kind", "once")
                .containsEntry("decision", "deny");
        // the four scopes, each with an allow and a deny: once (which
        // remembers nothing), session, project, user.
        assertThat(options).extracting(o -> o.get("scope"))
                .containsExactly("session", "session", "session", "session",
                        "project", "project", "user", "user");
        assertThat(options).extracting(o -> o.get("decision"))
                .containsExactly("allow", "deny", "allow", "deny", "allow", "deny",
                        "allow", "deny");
        // every option carries a hotkey, and the hotkeys are distinct
        // (two options with the same key would make one unreachable).
        assertThat(options).extracting(o -> o.get("hotkey")).doesNotHaveDuplicates();
    }

    @Test
    void aCategorisedCall_publishesTheWildcardPair(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(fakeTool("bash"), Map.of("command", "npm install left-pad"), "really?");

        Map<String, Object> payload = methods.firstParams();
        assertThat(optionList(payload)).as("a categorised call gets the wildcard pair").hasSize(10);

        // ★ THE SPECIFIC CATEGORY ★ the rule table emits the broad one
        // first ("shell.command") and the specific one after
        // ("shell.package_install").  The wildcard used to take the
        // FIRST -- so "allow all shell.command" would have allowed
        // EVERY bash command, which is not what the label says.
        Map<String, Object> wildcard = optionAt(payload, 9);
        assertThat(wildcard)
                .containsEntry("kind", "wildcard")
                .containsEntry("decision", "allow")
                .containsEntry("wildcardSubCategory", "shell.package_install");
        assertThat(optionAt(payload, 10))
                .containsEntry("kind", "wildcard")
                .containsEntry("decision", "deny")
                .containsEntry("wildcardSubCategory", "shell.package_install");
    }

    // --------------------------------------------------------------
    // 2. answering with the option's INDEX answers THAT option
    // --------------------------------------------------------------

    @Test
    void answeringWithAnOptionIndex_answersThatOption(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        CompletableFuture<PermissionResult> fut =
                prompter.ask(fakeTool("bash"), Map.of("command", "npm install left-pad"), "really?");

        // option 2 is "deny (this once)"
        methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "optionIndex", 2));

        assertThat(fut).isCompleted();
        assertThat(fut.join())
                .as("the daemon must answer with the option's own decision")
                .isInstanceOf(PermissionResult.Deny.class);
    }

    // --------------------------------------------------------------
    // 3. a remembered answer installs the rule -- ON THE DAEMON SIDE
    // --------------------------------------------------------------

    @Test
    void aRememberedAnswer_installsTheRule(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(fakeTool("bash"), Map.of("command", "npm install left-pad"), "really?");

        // option 3 is "allow for the rest of this session"
        Object res = methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "optionIndex", 3));

        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) res;
        assertThat(r).containsEntry("scope", "session");
        assertThat(r).containsEntry("remembered", Boolean.TRUE);

        ProjectPermissionPolicy policy = (ProjectPermissionPolicy) engine.policy();
        assertThat(policy.rules().allow)
                .as("the remembered answer must install a rule")
                .hasSize(1);
        Rule installed = policy.rules().allow.get(0);
        assertThat(installed.tool()).isEqualTo("bash");
        assertThat(installed.promptMatcher())
                .as("the rule applies to the call's own target")
                .contains("npm install left-pad");
        assertThat(installed.category())
                .as("the standard answers are TOOL rules, not category rules")
                .isNull();
    }

    @Test
    void theWildcardAnswer_installsACategoryRule_thePolicyHonours(@TempDir Path cwd) {
        System.setProperty("user.dir", cwd.toAbsolutePath().toString());
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        // a prompter that COUNTS the asks, so "the second call did not
        // ask" is a measurement and not an inference.
        AtomicInteger asks = new AtomicInteger();
        engine.setPermissionPrompter((tool, input, question) -> {
            asks.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        });

        prompter.ask(fakeTool("bash"), Map.of("command", "npm install left-pad"), "really?");

        // option 9 is "allow all shell.package_install (this project)"
        Object res = methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "optionIndex", 9));
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) res;
        assertThat(r).containsEntry("scope", "project");
        assertThat(r).containsEntry("remembered", Boolean.TRUE);

        ProjectPermissionPolicy policy = (ProjectPermissionPolicy) engine.policy();
        assertThat(policy.rules().allow).hasSize(1);
        Rule installed = policy.rules().allow.get(0);
        assertThat(installed.category())
                .as("the wildcard answer installs a CATEGORY rule")
                .isEqualTo("shell.package_install");

        // ★ THE POINT ★ the next package install is ALLOWED, and the
        // prompter is NOT reached -- the category rule is honoured by
        // the live policy.
        asks.set(0);
        PermissionResult verdict = policy.check(
                fakeTool("bash"), Map.of("command", "npm install right-pad"), null).join();
        assertThat(verdict)
                .as("the wildcard grant must allow the next package install")
                .isInstanceOf(PermissionResult.Allow.class);
        assertThat(asks.get()).as("the wildcard grant must not ask again").isZero();

        // ... and a DIFFERENT kind of call is still asked about.
        PermissionResult other = policy.check(
                fakeTool("bash"), Map.of("command", "rm -rf /tmp/x"), null).join();
        assertThat(asks.get()).as("a different category must still ask").isEqualTo(1);
        assertThat(other).isInstanceOf(PermissionResult.Allow.class); // the stub prompter allows
    }

    @Test
    void anAnswerWithoutAnOption_remembersNothing(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        CompletableFuture<PermissionResult> fut =
                prompter.ask(fakeTool("bash"), Map.of("command", "npm install left-pad"), "really?");

        // the pre-R477 shape: a decision and nothing else.
        methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "decision", "allow"));

        assertThat(fut.join()).isInstanceOf(PermissionResult.Allow.class);
        ProjectPermissionPolicy policy = (ProjectPermissionPolicy) engine.policy();
        assertThat(policy.rules().allow)
                .as("an answer with no scope remembers nothing")
                .isEmpty();
        assertThat(policy.rules().deny).isEmpty();
    }
}
