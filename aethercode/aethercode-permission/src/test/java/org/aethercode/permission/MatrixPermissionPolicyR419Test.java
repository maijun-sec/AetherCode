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

package org.aethercode.permission;

import org.aethercode.config.Action;
import org.aethercode.config.OpKind;
import org.aethercode.config.PermissionMatrix;
import org.aethercode.config.SkipConfirmationRegistry;
import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — the permission MATRIX must survive a rule rebuild.
 *
 * <p>The desktop's "always allow" affordance
 * ({@code AetherCodeMethods.permissionPolicyOverride}) appends one
 * allow/deny rule by REBUILDING the live policy. Before this round
 * the rebuild constructed a plain {@code ProjectPermissionPolicy},
 * which silently DROPPED everything the subclass carried:
 *
 * <ul>
 *   <li>the {@link PermissionMatrix} from {@code .aethercode/config.json}
 *       — so a path the user explicitly DENIED there became ALLOWED;</li>
 *   <li>the {@link SkipConfirmationRegistry} — so the skip-rounds
 *       escape hatch stopped working.</li>
 * </ul>
 *
 * <p>These tests pin the INVARIANT ("a copy keeps the matrix and the
 * registry"), not the spelling of a method name — a rename must not
 * turn this gate red, and a rebuild that drops the matrix must.
 */
class MatrixPermissionPolicyR419Test {

    /** {@code file_edit} maps to a fixed op kind, so the test does not
     *  depend on whether a path happens to exist on disk. */
    private static Tool editTool() {
        return Tools.build(new ToolDef(
                "file_edit",
                "a tool that edits",
                Tools.objectSchema(new java.util.LinkedHashMap<>()),
                (input, ctx) -> CompletableFuture.completedFuture(
                        Tool.ToolResult.of("edited"))));
    }

    private static PermissionMatrix denyEverything() {
        return new PermissionMatrix()
                .withOverride("file_edit", "*", OpKind.MODIFY, Action.DENY);
    }

    @Test
    void withRulesKeepsTheMatrixDeny() {
        Tool write = editTool();
        MatrixPermissionPolicy policy = new MatrixPermissionPolicy(
                denyEverything(), SettingsPermissions.empty(),
                PermissionMode.DEFAULT, null, Path.of("C:/proj"));

        // the matrix denies the call.
        PermissionResult before = policy.check(write,
                Map.of("file_path", "C:/proj/secret.txt"),
                Tool.CallContext.of("s1")).join();
        assertThat(before).isInstanceOf(PermissionResult.Deny.class);

        // rebuild the policy to append an unrelated allow rule — the
        // shape the "always allow" RPC uses.
        SettingsPermissions updated = SettingsPermissions.empty();
        updated.allow = new java.util.ArrayList<>();
        updated.allow.add(new Rule("file_edit", null, "always"));
        MatrixPermissionPolicy rebuilt = policy.withRules(updated);

        // the matrix must STILL deny. before R419 this returned Allow,
        // because the rebuild produced a plain ProjectPermissionPolicy.
        PermissionResult after = rebuilt.check(write,
                Map.of("file_path", "C:/proj/secret.txt"),
                Tool.CallContext.of("s1")).join();
        assertThat(after)
                .as("the matrix must survive a rule rebuild")
                .isInstanceOf(PermissionResult.Deny.class);
    }

    @Test
    void withRulesKeepsTheSkipConfirmationRegistry() {
        MatrixPermissionPolicy policy = new MatrixPermissionPolicy(
                new PermissionMatrix(), SettingsPermissions.empty(),
                PermissionMode.DEFAULT, null, Path.of("C:/proj"));
        SkipConfirmationRegistry registry = new SkipConfirmationRegistry();
        registry.set("s1", 1);
        policy.setSkipConfirmationRegistry(registry);

        MatrixPermissionPolicy rebuilt = policy.withRules(SettingsPermissions.empty());
        assertThat(rebuilt.skipConfirmationRegistry())
                .as("the skip registry must survive a rule rebuild")
                .isNotNull();
        assertThat(rebuilt.skipConfirmationRegistry().remaining("s1")).isEqualTo(1);
    }

    @Test
    void withModeAlsoKeepsTheMatrix() {
        // the sibling copy-method must not lose it either — the mode
        // path had exactly this bug and was fixed in an earlier round.
        Tool write = editTool();
        MatrixPermissionPolicy policy = new MatrixPermissionPolicy(
                denyEverything(), SettingsPermissions.empty(),
                PermissionMode.DEFAULT, null, Path.of("C:/proj"));

        MatrixPermissionPolicy swapped = policy.withMode(PermissionMode.ACCEPT_TASK);
        PermissionResult after = swapped.check(write,
                Map.of("file_path", "C:/proj/secret.txt"),
                Tool.CallContext.of("s1")).join();
        assertThat(after).isInstanceOf(PermissionResult.Deny.class);
    }

    @Test
    void everyCopyMethodKeepsTheSkipConfirmationRegistry() {
        // R419: the registry is a daemon-scoped object the engine owns
        // ONE of. A copy that drops the reference silently kills the
        // ASK -> ALLOW short-circuit, so all three copy methods must
        // carry it — not just the one the "always allow" path happens
        // to use. (The mode path had this hole too: the engine
        // re-installed the registry on swap, but the policy itself was
        // left in a state where a check performed on the copy — before
        // any swap — would not short-circuit.)
        MatrixPermissionPolicy policy = new MatrixPermissionPolicy(
                new PermissionMatrix(), SettingsPermissions.empty(),
                PermissionMode.DEFAULT, null, Path.of("C:/proj"));
        SkipConfirmationRegistry registry = new SkipConfirmationRegistry();
        registry.set("s1", 3);
        policy.setSkipConfirmationRegistry(registry);

        assertThat(policy.withRules(SettingsPermissions.empty()).skipConfirmationRegistry())
                .as("withRules must carry the registry")
                .isSameAs(registry);
        assertThat(policy.withMode(PermissionMode.ACCEPT_TASK).skipConfirmationRegistry())
                .as("withMode must carry the registry")
                .isSameAs(registry);
        assertThat(policy.withMatrix(new PermissionMatrix()).skipConfirmationRegistry())
                .as("withMatrix must carry the registry")
                .isSameAs(registry);
    }

    @Test
    void withRulesKeepsTheModeAndThePrompter() {
        ToolPermissionPrompter prompter = (t, i, q) ->
                CompletableFuture.completedFuture(PermissionResult.Deny.of("user said no"));
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.ACCEPT_TASK, prompter);
        ProjectPermissionPolicy rebuilt = policy.withRules(SettingsPermissions.empty());
        assertThat(rebuilt.mode()).isEqualTo(PermissionMode.ACCEPT_TASK);
        assertThat(rebuilt.prompter()).isSameAs(prompter);
    }
}
