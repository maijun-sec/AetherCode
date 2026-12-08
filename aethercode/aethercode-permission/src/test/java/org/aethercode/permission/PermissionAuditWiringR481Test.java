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
import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R481: the permission decisions leave a trail.
 *
 * <p>Before this round the daemon ruled on every tool call and said
 * NOTHING about it anywhere: the audit implementation existed, was
 * complete, was tested -- and had no production caller at all.
 *
 * <p>These cases pin the PRODUCERS.  The prompter's half lives in the
 * protocol module ({@code JsonRpcPermissionPrompterAuditR481Test}).
 */
class PermissionAuditWiringR481Test {

    @TempDir
    Path tmp;

    private PermissionAuditLog log;

    @BeforeEach
    void setUp() {
        log = new PermissionAuditLog(tmp.resolve("permission-audit.jsonl"));
        PermissionAuditLog.setInstanceForTesting(log);
    }

    @AfterEach
    void tearDown() {
        PermissionAuditLog.clearForTesting();
    }

    private static Tool tool(String name, boolean readOnly) {
        return new Tool() {
            @Override public String name() { return name; }
            @Override public String description() { return name; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public boolean isReadOnly(Map<String, Object> input) { return readOnly; }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(ToolResult.of("ok"));
            }
        };
    }

    @Test
    void denyRule_leavesADenyRowWithTheRuleReason() {
        SettingsPermissions sp = SettingsPermissions.empty();
        sp.deny = List.of(new Rule("bash", "rm -rf /", "danger"));
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(sp, PermissionMode.DEFAULT, null);

        p.check(tool("bash", false), Map.of("command", "rm -rf /"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.DENY);
        assertThat(e.toolName()).isEqualTo("bash");
        assertThat(e.actor()).isEqualTo(PermissionAuditLog.ACTOR_SYSTEM);
        assertThat(e.reason()).isEqualTo("danger");
        assertThat(e.input()).containsEntry("command", "rm -rf /");
    }

    @Test
    void allowRule_leavesAnAllowRow() {
        SettingsPermissions sp = SettingsPermissions.empty();
        sp.allow = List.of(new Rule("bash", "git status", "status is safe"));
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(sp, PermissionMode.DEFAULT, null);

        p.check(tool("bash", false), Map.of("command", "git status"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
        assertThat(e.reason()).isEqualTo("status is safe");
    }

    @Test
    void bypassMode_leavesAnAllowRowNamingTheMode() {
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.BYPASS_PERMISSIONS, null);

        p.check(tool("bash", false), Map.of("command", "ls"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
        assertThat(e.reason()).contains("BYPASS_PERMISSIONS");
    }

    @Test
    void noPrompter_leavesAnAllowRowSayingSo() {
        // The dangerous default (nobody to ask => allow) is exactly the
        // kind of decision an operator has to be able to find afterwards.
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, null);

        p.check(tool("bash", false), Map.of("command", "rm -rf /tmp/x"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
        assertThat(e.reason()).contains("no prompter");
    }

    @Test
    void matrixDeny_leavesADenyRow() {
        // The matrix rules BEFORE the rule list, so this decision never
        // reaches the parent's check() -- it needs its own row.
        PermissionMatrix m = new PermissionMatrix()
                .withOverride("file_write", "/etc/**", OpKind.CREATE, Action.DENY);
        MatrixPermissionPolicy p = new MatrixPermissionPolicy(
                m, SettingsPermissions.empty(), PermissionMode.BYPASS_PERMISSIONS, null, tmp);

        p.check(tool("file_write", false), Map.of("file_path", "/etc/passwd"), null).join();

        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.DENY);
        assertThat(e.reason()).contains("matrix");
    }

    @Test
    void matrixAllow_leavesAnAllowRow() {
        PermissionMatrix m = new PermissionMatrix()
                .withOverride("file_write", "scripts/**", OpKind.CREATE, Action.ALLOW);
        MatrixPermissionPolicy p = new MatrixPermissionPolicy(
                m, SettingsPermissions.empty(), PermissionMode.DEFAULT, null, tmp);

        p.check(tool("file_write", false), Map.of("file_path", "scripts/build.sh"), null).join();

        assertThat(log.totalCount()).isEqualTo(1);
        assertThat(log.all().get(0).decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
    }

    @Test
    void aCopiedPolicy_keepsLeavingRows() {
        // The trail lives in the process-wide log, so a policy copy
        // (withMode / withRules) cannot drop it -- the copy is what the
        // daemon installs when the user flips the mode dropdown.
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, null);
        ProjectPermissionPolicy copy = p.withMode(PermissionMode.BYPASS_PERMISSIONS);

        copy.check(tool("bash", false), Map.of("command", "ls"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isEqualTo(1);
    }

    @Test
    void theAskPath_leavesTheAnswerToThePrompter() {
        // The policy does NOT know who answered the prompt -- only the
        // prompter does.  So the policy writes nothing here; the
        // prompter writes the ask and the verdict.
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT,
                (t, i, q) -> CompletableFuture.completedFuture(new PermissionResult.Allow(i)));

        p.check(tool("bash", false), Map.of("command", "ls"), Tool.CallContext.of("s")).join();

        assertThat(log.totalCount()).isZero();
    }

    @Test
    void aNullValueInTheInput_doesNotBreakTheDecision() {
        // Map.copyOf() rejects null values, and a tool input off the
        // model may well carry one.  The audit must not throw inside a
        // permission check.
        SettingsPermissions sp = SettingsPermissions.empty();
        sp.deny = List.of(new Rule("bash", null, "nope"));
        ProjectPermissionPolicy p = new ProjectPermissionPolicy(sp, PermissionMode.DEFAULT, null);
        Map<String, Object> input = new java.util.HashMap<>();
        input.put("command", "ls");
        input.put("file_path", null);

        PermissionResult r = p.check(tool("bash", false), input, Tool.CallContext.of("s")).join();

        assertThat(r).isInstanceOf(PermissionResult.Deny.class);
        assertThat(log.totalCount()).isEqualTo(1);
        assertThat(log.all().get(0).input()).containsKey("file_path");
    }
}
