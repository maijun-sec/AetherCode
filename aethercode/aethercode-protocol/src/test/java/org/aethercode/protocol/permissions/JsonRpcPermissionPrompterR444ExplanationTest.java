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
import org.aethercode.permission.categorize.RiskExplanation;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R444 — the ask says WHY it is asking.
 *
 * <h2>★ THE PROMISE THAT WAS NOT KEPT ★</h2>
 *
 * <p>The engine has carried a rule table since T-233/T-234: it knows which
 * rules fired for a call and which categories they emit. The permission
 * payload did not: it carried {@code requestId}, {@code runId}, {@code tool},
 * {@code input}, {@code reason} and {@code riskLevel} — and nothing else. So
 * the user was told "risk: high" and never told which rule made it high.
 *
 * <h2>★ THREE STATES, NOT TWO ★</h2>
 *
 * <p>The payload has to distinguish:
 *
 * <ul>
 *   <li><em>classified, and a rule fired</em> — {@code matchedRules} is
 *       non-empty;</li>
 *   <li><em>classified, and no rule fired</em> — {@code matchedRules} is
 *       present and EMPTY (that is an answer: "no specific rule matched");</li>
 *   <li><em>not classified at all</em> — the fields are ABSENT.</li>
 * </ul>
 *
 * <p>Collapsing the second and the third is the bug this test exists to
 * prevent: a renderer that cannot tell them apart either invents an
 * explanation ("no rule matched" for a call nobody classified) or shows
 * nothing at all for a call that WAS classified.
 *
 * <h2>★ NO SECOND RISK LEVEL ★</h2>
 *
 * <p>The table has a risk level of its own, and it is NOT the level that
 * decided the ask — {@code ToolRisk.level} did (R470 / B48: the level
 * moved out of this module into the permission module, where the
 * vocabulary it is expressed in lives). Publishing
 * both would leave the renderer unable to tell which one the ask turned on.
 * So the explanation carries the categories and the matched rules and
 * nothing else: {@link RiskExplanation} has exactly two components, and this
 * test pins that structurally rather than by reading a field name.
 */
class JsonRpcPermissionPrompterR444ExplanationTest {

    /** Minimal {@link Tool} stub. */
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

    /** Captures the emitted notification so the test can read the REAL payload. */
    private static final class StubMethods extends AetherCodeMethods {
        private final List<JsonRpcNotification> out;

        StubMethods(Path cwd) {
            this(cwd, new ArrayList<>());
        }

        private StubMethods(Path cwd, List<JsonRpcNotification> sink) {
            super(new AetherCodeEngine.Builder()
                            .cwd(cwd)
                            .tools(List.<Tool>of())
                            .build(),
                    sink::add);
            this.out = sink;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> firstParams() {
            return paramsAt(0);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> paramsAt(int index) {
            return (Map<String, Object>) out.get(index).params();
        }

        String firstRequestId() {
            return String.valueOf(firstParams().get("requestId"));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        assertThat(v).as("payload must carry '" + key + "'").isNotNull();
        return (List<String>) v;
    }

    // --------------------------------------------------------------
    // The rules that fired travel with the ask.
    // --------------------------------------------------------------

    @Test
    void theAsk_publishesTheRulesThatFired(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        // `rm -rf` trips the table's `shell.destructive` rule.
        prompter.ask(fakeTool("bash"), Map.of("command", "rm -rf /tmp/x"), "really?");

        Map<String, Object> p = methods.firstParams();
        assertThat(stringList(p, "matchedRules"))
                .as("the rule that made this risky must reach the client")
                .contains("shell.destructive");
        assertThat(stringList(p, "categories"))
                .as("the categories the matched rules emitted must reach the client")
                .contains("shell.destructive", "shell.command");
    }

    @Test
    void theExplanation_carriesNoRiskLevelOfItsOwn() {
        // ★ STRUCTURAL, NOT A FIELD-NAME CHECK ★ a test that read the
        // payload for "risk" would pass even if a second level were
        // published under another name. The record's own shape is the
        // contract: two components, and neither of them is a level.
        List<String> comps = Arrays.stream(RiskExplanation.class.getRecordComponents())
                .map(c -> c.getName())
                .toList();
        assertThat(comps)
                .as("the explanation carries categories and matched rules, and NO risk level")
                .containsExactly("categories", "matchedRules");
    }

    @Test
    void thePublishedLevel_isTheOneThatDecidedTheAsk(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(fakeTool("bash"), Map.of("command", "rm -rf /tmp/x"), "really?");

        // `rm -rf` is CRITICAL for the prompter's own classifier. The
        // table's verdict for the same call is HIGH (the table has no
        // critical). If the table's level had been published, the user
        // would read "high" for a call the daemon called critical.
        Map<String, Object> p = methods.firstParams();
        assertThat(p.get("riskLevel")).isEqualTo("critical");
    }

    // --------------------------------------------------------------
    // "no rule matched" and "not classified" are DIFFERENT answers.
    // --------------------------------------------------------------

    @Test
    void aCallThatMatchesNoRule_publishesEmptyLists_notAbsentFields(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        // `bash` with a command no rule matches. The prompter still
        // asks (every bash call is at least high risk for it), so the
        // payload IS published — and the table had its answer: nothing
        // matched.
        prompter.ask(fakeTool("bash"), Map.of("command", "hello world"), "really?");

        Map<String, Object> p = methods.firstParams();
        assertThat(p).containsKey("matchedRules");
        assertThat(stringList(p, "matchedRules"))
                .as("no rule matched IS an answer — it must be an empty list, not a missing field")
                .isEmpty();
        assertThat(stringList(p, "categories")).isEmpty();
    }

    @Test
    void anAskWithoutAnExplanation_publishesNoExplanationFields(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        // The overridable method, called directly — no explanation was
        // ever produced, so the payload must NOT claim "no rule matched".
        methods.askPermission("run-1", "bash", Map.of(), "risky", "high");

        Map<String, Object> p = methods.firstParams();
        assertThat(p).doesNotContainKey("matchedRules");
        assertThat(p).doesNotContainKey("categories");
    }

    @Test
    void theExplanation_doesNotLeakIntoTheNextAsk(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(fakeTool("bash"), Map.of("command", "rm -rf /tmp/x"), "really?");
        methods.askPermission("run-2", "bash", Map.of(), "risky", "high");

        Map<String, Object> second = methods.paramsAt(1);
        // ★ The field is cleared on the way out ★ a leaked explanation
        // would tell the user the SECOND call matched `shell.destructive`
        // because the FIRST one did.
        assertThat(second).doesNotContainKey("matchedRules");
        assertThat(second).doesNotContainKey("categories");
    }

    @Test
    void theWrapper_carriesTheVerdictThrough(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);
        RiskExplanation verdict = new RiskExplanation(
                List.of("shell.command", "shell.destructive"),
                List.of("shell.destructive"));

        methods.askPermissionWithExplanation(
                "run-1", "bash", Map.of("command", "rm -rf /tmp/x"), "risky", "critical", 60_000L, verdict);

        Map<String, Object> p = methods.firstParams();
        assertThat(stringList(p, "matchedRules")).containsExactly("shell.destructive");
        assertThat(stringList(p, "categories")).containsExactly("shell.command", "shell.destructive");
    }

    @Test
    void anEmptyVerdict_publishesEmptyLists_ratherThanNothing(@TempDir Path cwd) {
        StubMethods methods = new StubMethods(cwd);

        methods.askPermissionWithExplanation(
                "run-1", "bash", Map.of(), "risky", "high", 60_000L, RiskExplanation.EMPTY);

        Map<String, Object> p = methods.firstParams();
        assertThat(stringList(p, "matchedRules")).isEmpty();
        assertThat(stringList(p, "categories")).isEmpty();
    }
}
