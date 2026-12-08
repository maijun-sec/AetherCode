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
import org.aethercode.permission.PermissionAuditLog;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.methods.AetherCodeMethods.PermissionDecision;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R481: the prompter's half of the permission decision trail.
 *
 * <p>The policy cannot audit the ask path on its own: only the
 * prompter knows whether a HUMAN answered or the risk policy
 * auto-approved the call.  So the prompter writes both -- the ask
 * itself and the verdict -- and the policy stays out of it.
 *
 * <p>The policy's half lives in the permission module
 * ({@code PermissionAuditWiringR481Test}).
 */
class JsonRpcPermissionPrompterAuditR481Test {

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

    private static Tool tool(String name) {
        return new Tool() {
            @Override public String name() { return name; }
            @Override public String description() { return name; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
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

    /** A fake daemon whose ask either answers at once or never answers. */
    private static final class FakeMethods extends AetherCodeMethods {
        private final PermissionDecision decision;
        private final boolean answer;
        private final AtomicInteger askCalls = new AtomicInteger(0);
        /** flipped by the auto-approval case */
        boolean autoApproveLowRisk;

        FakeMethods(PermissionDecision decision, boolean answer) {
            super(engineFor(), n -> { /* swallow */ });
            this.decision = decision;
            this.answer = answer;
        }

        private static AetherCodeEngine engineFor() {
            try {
                Path dir = java.nio.file.Files.createTempDirectory("r481-prompter");
                return new AetherCodeEngine.Builder()
                        .cwd(dir)
                        .tools(List.<org.aethercode.core.tool.Tool>of())
                        .build();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        @Override public boolean isAutoApproveLowRisk() { return autoApproveLowRisk; }
        @Override public boolean isAutoApproveMediumHigh() { return false; }
        @Override public boolean isAskMode() { return false; }
        @Override public long recordAutoApproved(String toolName, Map<String, Object> input,
                                                String reason, String riskLevel) {
            return 0L;
        }
        @Override public CompletableFuture<PermissionDecision> askPermission(
                String runId, String toolName, Map<String, Object> input,
                String question, String riskLevel) {
            askCalls.incrementAndGet();
            if (!answer) {
                // nobody ever answers -> the prompter's timeout fires
                return new CompletableFuture<>();
            }
            return CompletableFuture.completedFuture(decision);
        }
        int askCalls() { return askCalls.get(); }
    }

    @Test
    void aHumanApproval_leavesAnAskRowAndAVerdictRow() throws Exception {
        FakeMethods m = new FakeMethods(
                new PermissionDecision(AetherCodeMethods.DECISION_ALLOW, "ok"), true);
        JsonRpcPermissionPrompter p = new JsonRpcPermissionPrompter(m);

        PermissionResult r = p.ask(tool("file_write"), Map.of("file_path", "/tmp/a"), "write a?").get();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(log.totalCount()).isEqualTo(2);

        PermissionAuditLog.Entry ask = log.all().get(0);
        assertThat(ask.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ASK);
        assertThat(ask.actor()).isEqualTo(PermissionAuditLog.ACTOR_SYSTEM);
        assertThat(ask.reason()).isEqualTo("write a?");

        PermissionAuditLog.Entry verdict = log.all().get(1);
        assertThat(verdict.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
        assertThat(verdict.actor()).isEqualTo(PermissionAuditLog.ACTOR_USER);
    }

    @Test
    void aHumanDenial_leavesTheUsersOwnWordsAsTheReason() throws Exception {
        FakeMethods m = new FakeMethods(
                new PermissionDecision(AetherCodeMethods.DECISION_DENY, "denied by policy",
                        "write to /tmp first"), true);
        JsonRpcPermissionPrompter p = new JsonRpcPermissionPrompter(m);

        PermissionResult r = p.ask(tool("file_write"), Map.of("file_path", "/etc/a"), "write a?").get();

        assertThat(r).isInstanceOf(PermissionResult.Deny.class);
        assertThat(log.totalCount()).isEqualTo(2);
        PermissionAuditLog.Entry verdict = log.all().get(1);
        assertThat(verdict.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.DENY);
        assertThat(verdict.actor()).isEqualTo(PermissionAuditLog.ACTOR_USER);
        assertThat(verdict.reason()).contains("write to /tmp first");
    }

    @Test
    void theRiskAutoApproval_leavesOneRowAndNoAskRow() throws Exception {
        // The risk policy answered -- NOBODY was asked, so there is no
        // ASK row and the actor is the system.
        FakeMethods m = new FakeMethods(
                new PermissionDecision(AetherCodeMethods.DECISION_ALLOW, "ok"), true);
        m.autoApproveLowRisk = true;
        JsonRpcPermissionPrompter p = new JsonRpcPermissionPrompter(m);

        PermissionResult r = p.ask(tool("file_read"), Map.of("path", "/tmp/a"), "read a?").get();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(m.askCalls()).isZero();
        assertThat(log.totalCount()).isEqualTo(1);
        PermissionAuditLog.Entry e = log.all().get(0);
        assertThat(e.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ALLOW);
        assertThat(e.actor()).isEqualTo(PermissionAuditLog.ACTOR_SYSTEM);
        assertThat(e.reason()).contains("auto-approved");
        assertThat(log.askCount()).isZero();
    }

    @Test
    void aTimeout_leavesADenyRowCreditedToTheSystem() throws Exception {
        // Nobody answered, so the SYSTEM denied it.  Writing "user"
        // there would put a decision no human made into the trail.
        FakeMethods m = new FakeMethods(
                new PermissionDecision(AetherCodeMethods.DECISION_ALLOW, "ok"), false);
        JsonRpcPermissionPrompter p = new JsonRpcPermissionPrompter(m, 50L);

        PermissionResult r = p.ask(tool("file_write"), Map.of("file_path", "/tmp/a"), "write a?").get();

        assertThat(r).isInstanceOf(PermissionResult.Deny.class);
        assertThat(log.totalCount()).isEqualTo(2);
        assertThat(log.all().get(0).decision()).isEqualTo(PermissionAuditLog.Entry.Decision.ASK);
        PermissionAuditLog.Entry verdict = log.all().get(1);
        assertThat(verdict.decision()).isEqualTo(PermissionAuditLog.Entry.Decision.DENY);
        assertThat(verdict.actor()).isEqualTo(PermissionAuditLog.ACTOR_SYSTEM);
    }
}
