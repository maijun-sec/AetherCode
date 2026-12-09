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

package org.aethercode.protocol.methods;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.permission.PermissionAuditLog;
import org.aethercode.permission.categorize.CategoryResult;
import org.aethercode.permission.categorize.Risk;
import org.aethercode.permission.prompt.ConsentOption;
import org.aethercode.permission.prompt.ConsentOptionMatrix;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ★ R492: THE SCOPE THE USER PICKED IS ON THE ANSWER, AND THE TRAIL
 * HAS A QUERY PATH ★
 *
 * <h2>★ THE GAP THIS CLASS EXISTS FOR ★</h2>
 *
 * <p>Register row 131: the user's answer named a SCOPE (once / session /
 * project / user), the scope decided what would happen next time, and
 * nothing anywhere said so -- the scope was dropped between the answer
 * and the trail, so the trail could not tell "allowed once" from
 * "allowed from now on".
 *
 * <p>Register row 132: the permission trail was written on every tool
 * call and read back by nothing -- no RPC, no panel, no query -- so
 * "which high-risk calls did this project approve last week?" could
 * only be answered by hand, with a text editor.
 *
 * <h2>★ WHAT IS PINNED ★</h2>
 *
 * <ul>
 *   <li>★ <b>the answer carries the scope it took effect at</b> -- the
 *       one that was INSTALLED, not the one that was asked for;</li>
 *   <li>★ <b>a one-off answer carries no scope</b> -- "this once" and
 *       "from now on" are different decisions, and only one of them
 *       changes what happens next;</li>
 *   <li>★ <b>the old {@code isPersist()} is gone</b> -- it asked the
 *       same question from the decision NAME, and it had no reader;</li>
 *   <li>★ <b>the query path answers with rows</b> -- and says so when
 *       the trail is not enabled, instead of returning an empty list
 *       that reads as "nothing happened";</li>
 *   <li>★ <b>the query path is registered</b> -- an RPC nobody
 *       registers is a method, not a feature.</li>
 * </ul>
 */
class PermissionAuditR492Test {

    /** ★ R492: A PROJECT-SCOPED ANSWER PERSISTS A RULE ★ and the
     *  project-scope document is resolved from {@code user.dir} -- so
     *  a test that answers "allow for this project" writes a rule
     *  document into the WORKING DIRECTORY unless {@code user.dir}
     *  points somewhere else.  Leaving it alone means the test writes
     *  into the developer's checkout, and the NEXT test in the same
     *  JVM loads that rule and counts it as its own.
     *
     *  ⇒ every test here runs with {@code user.dir} in a temp dir. */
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

    private static final class RecordingClient implements ChatClient {
        @Override
        public Stream<StreamEvent> stream(List<Message> m, String sp, List<Tool> tools) {
            return Stream.of(
                    new StreamEvent.RunStart("r1", "stub"),
                    new StreamEvent.TextDelta("ok"),
                    new StreamEvent.RunEnd("end_turn", List.of()));
        }
        @Override public String modelId() { return "stub"; }
    }

    private static final class Rig {
        final AetherCodeEngine engine;
        final AetherCodeMethods methods;
        final List<JsonRpcNotification> notifications = new CopyOnWriteArrayList<>();

        Rig(Path cwd) {
            engine = new AetherCodeEngine.Builder()
                    .cwd(cwd)
                    .tools(List.of(stubTool("bash")))
                    .build();
            engine.setChatClient(new RecordingClient());
            methods = new AetherCodeMethods(engine, notifications::add);
        }
    }

    private static Tool stubTool(String name) {
        return org.aethercode.core.tool.Tools.build(new org.aethercode.core.tool.ToolDef(
                name, name, Map.of("type", "object", "properties", Map.of()),
                (input, ctx) -> CompletableFuture.completedFuture(
                        Tool.ToolResult.of("ok"))));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    private static List<ConsentOption> options() {
        CategoryResult cat = new CategoryResult(
                List.of("shell.command", "shell.package_install"),
                Risk.HIGH, List.of());
        return ConsentOptionMatrix.build(cat, "proj-1");
    }

    // ------------------------------------------------------------------
    //  the answer carries the scope it took effect at
    // ------------------------------------------------------------------

    @Test
    void aRememberedAnswerCarriesTheScopeItTookEffectAt(@TempDir Path cwd) throws Exception {
        Rig rig = new Rig(cwd);
        CompletableFuture<AetherCodeMethods.PermissionDecision> fut =
                rig.methods.askPermissionWithConsentOptions(
                        "r1", "bash", Map.of("command", "npm install left-pad"),
                        "high risk", "high", 30_000L, null, options());
        String requestId = awaitRequestId(rig);

        Map<String, Object> resp = asMap(rig.methods.permissionResponse(
                Map.of("requestId", requestId, "optionIndex", 5)));

        assertThat(resp).containsEntry("ok", true);
        assertThat(resp).containsEntry("remembered", Boolean.TRUE);
        assertThat(resp).containsEntry("scope", "project");
        AetherCodeMethods.PermissionDecision decision = fut.get(5, TimeUnit.SECONDS);
        assertThat(decision.rememberedScope())
                .as("the answer must carry the scope that took effect")
                .isEqualTo("project");
    }

    @Test
    void aOneOffAnswerCarriesNoScope(@TempDir Path cwd) throws Exception {
        Rig rig = new Rig(cwd);
        CompletableFuture<AetherCodeMethods.PermissionDecision> fut =
                rig.methods.askPermissionWithConsentOptions(
                        "r1", "bash", Map.of("command", "ls"),
                        "high risk", "high", 30_000L, null, options());
        String requestId = awaitRequestId(rig);

        Map<String, Object> resp = asMap(rig.methods.permissionResponse(
                Map.of("requestId", requestId, "optionIndex", 1)));

        assertThat(resp).containsEntry("ok", true);
        assertThat(resp).containsEntry("remembered", Boolean.FALSE);
        AetherCodeMethods.PermissionDecision decision = fut.get(5, TimeUnit.SECONDS);
        assertThat(decision.rememberedScope())
                .as("'this once' remembers nothing -- so it carries no scope")
                .isNull();
    }

    @Test
    void theOldIsPersistIsGone() {
        // ★ R492: isPersist() asked "does this answer persist?" from the
        // DECISION NAME -- and it had no reader at all ("always_allow" and
        // "allow" behaved identically).  The scope answers the same
        // question with the fact that carries it, so the old shape is
        // retired rather than kept next to the new one.
        for (java.lang.reflect.Method m
                : AetherCodeMethods.PermissionDecision.class.getDeclaredMethods()) {
            assertThat(m.getName())
                    .as("PermissionDecision.isPersist must be retired -- the scope replaced it")
                    .isNotEqualTo("isPersist");
        }
    }

    // ------------------------------------------------------------------
    //  the query path
    // ------------------------------------------------------------------

    @Test
    void theQueryPathAnswersWithTheRows(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("permission-audit.jsonl"));
        log.record("bash", new PermissionResult.Allow(Map.of("command", "rm -rf /")),
                "user", "user approved", "project", "high", Map.of("command", "rm -rf /"));
        log.record("file_read", new PermissionResult.Allow(Map.of("file_path", "a.txt")),
                "system", "no prompter installed: auto-allow", Map.of("file_path", "a.txt"));
        try {
            PermissionAuditLog.setInstanceForTesting(log);
            PermissionMethods methods = new PermissionMethods(
                    new org.aethercode.permission.grants.GrantsStorage(),
                    org.aethercode.permission.audit.GrantsAuditLog.forUserHome(tmp),
                    tmp, "proj-1", tmp);

            Map<String, Object> out = asMap(methods.audit(Map.of("risk", "high")));

            assertThat(out).containsEntry("ok", true);
            assertThat(out.get("count")).isEqualTo(1);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> entries = (List<Map<String, Object>>) out.get("entries");
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0))
                    .containsEntry("tool", "bash")
                    .containsEntry("decision", "allow")
                    .containsEntry("actor", "user")
                    .containsEntry("scope", "project")
                    .containsEntry("risk", "high");
        } finally {
            PermissionAuditLog.clearForTesting();
        }
    }

    @Test
    void theQueryPathSaysSoWhenTheTrailIsNotEnabled(@TempDir Path tmp) {
        PermissionAuditLog.clearForTesting();
        PermissionMethods methods = new PermissionMethods(
                new org.aethercode.permission.grants.GrantsStorage(),
                org.aethercode.permission.audit.GrantsAuditLog.forUserHome(tmp),
                tmp, "proj-1", tmp);

        Map<String, Object> out = asMap(methods.audit(Map.of()));

        assertThat(out).containsEntry("ok", true);
        assertThat(out.get("count")).isEqualTo(0);
        assertThat(out.get("entries")).isEqualTo(List.of());
        assertThat(String.valueOf(out.get("note")))
                .as("an empty list that reads as 'nothing happened' is a lie")
                .contains("not initialised");
    }

    @Test
    void theQueryPathIsRegistered() {
        PermissionMethods methods = new PermissionMethods(
                new org.aethercode.permission.grants.GrantsStorage(),
                org.aethercode.permission.audit.GrantsAuditLog.forUserHome(null),
                null, "proj-1", Path.of("."));
        JsonRpcDispatcher dispatcher = new JsonRpcDispatcher(m -> { });
        methods.registerAll(dispatcher);

        assertThat(dispatcher.hasMethod("permission/audit"))
                .as("an RPC nobody registers is a method, not a feature")
                .isTrue();
    }

    // ------------------------------------------------------------------
    //  helpers
    // ------------------------------------------------------------------

    private static String awaitRequestId(Rig rig) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            for (JsonRpcNotification n : rig.notifications) {
                Object params = n.params();
                if (!(params instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) params;
                Object id = m.get("requestId");
                if (id instanceof String s && !s.isBlank()) return s;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no permission_request arrived; notifications: "
                + rig.notifications);
    }
}
