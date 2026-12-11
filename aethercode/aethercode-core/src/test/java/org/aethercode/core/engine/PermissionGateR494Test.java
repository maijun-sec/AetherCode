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

package org.aethercode.core.engine;

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R494: a BROKEN permission policy is not an ALLOW.
 *
 * <p>THE DEFECT: the judgement treated "the policy took no position" and
 * "the policy threw" as the same thing, and both fell through to the tool's
 * own {@code checkPermissions}.  Most tools' own check ALLOWS (the default in
 * {@code Tools} is allow; only the self-guarding tools refuse), so a broken
 * permission layer turned into an ALLOW: the tool ran, the policy was broken,
 * and the only trace was a WARN line.
 *
 * <p>THE RULING: a broken policy closes the MUTATING half.
 *
 * <ul>
 *   <li>a mutating call is REFUSED, with a reason that says what to do;</li>
 *   <li>a read-only call still falls through to the tool's own check -- that
 *       is a statement about the TOOL, not about the policy;</li>
 *   <li>the failure rides on the decision, so every path can say it out
 *       loud, at ERROR.</li>
 * </ul>
 */
class PermissionGateR494Test {

    /** A tool that says whether it mutates, and counts its own checks. */
    private static final class StubTool implements Tool {
        private final PermissionResult ownVerdict;
        private final boolean readOnly;
        final AtomicInteger ownChecks = new AtomicInteger(0);

        StubTool(PermissionResult ownVerdict, boolean readOnly) {
            this.ownVerdict = ownVerdict;
            this.readOnly = readOnly;
        }

        @Override public String name() { return "stub_tool"; }
        @Override public String description() { return "a stub"; }
        @Override public Map<String, Object> inputSchema() { return Map.of(); }
        @Override public boolean isReadOnly(Map<String, Object> input) { return readOnly; }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            ownChecks.incrementAndGet();
            return CompletableFuture.completedFuture(ownVerdict);
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new ToolResult("ok"));
        }
    }

    private static Tool.CallContext ctx() {
        return new Tool.CallContext("sess-1", null, Map.of());
    }

    private static PermissionPolicy exploding() {
        return (t, input, c) -> {
            throw new IllegalStateException("the policy exploded");
        };
    }

    @Test
    void aBrokenPolicyRefusesAMutatingCall() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()), false);

        PermissionGate.Decision d = PermissionGate.evaluate(exploding(), tool, Map.of(), ctx());

        assertThat(d.kind())
                .as("a broken permission layer must not become an allow")
                .isEqualTo(PermissionGate.Kind.DENY);
        assertThat(d.message())
                .as("the model has to be told what to do about it")
                .contains("fix the permission configuration");
        assertThat(d.policyError()).isNotNull();
        assertThat(d.policyError().getMessage()).contains("exploded");
    }

    @Test
    void aBrokenPolicyNeverAsksTheToolsOwnCheckForAMutatingCall() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()), false);

        PermissionGate.evaluate(exploding(), tool, Map.of(), ctx());

        assertThat(tool.ownChecks.get())
                .as("the tool's own check mostly allows -- asking it here is "
                        + "exactly how a broken policy became an allow")
                .isZero();
    }

    @Test
    void aBrokenPolicyStillFallsThroughForAReadOnlyCall() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()), true);

        PermissionGate.Decision d = PermissionGate.evaluate(exploding(), tool, Map.of(), ctx());

        assertThat(d.kind())
                .as("a read-only call cannot have side effects, so it is not "
                        + "the mutating half that gets closed")
                .isEqualTo(PermissionGate.Kind.ALLOW);
        assertThat(tool.ownChecks.get()).isEqualTo(1);
        assertThat(d.policyError())
                .as("the caller still has to be able to say the policy was broken")
                .isNotNull();
    }

    @Test
    void theReadOnlyHalfStillCarriesTheFailureForTheCaller() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()), true);

        PermissionGate.Decision d = PermissionGate.evaluate(exploding(), tool, Map.of(), ctx());

        assertThat(BrokenPolicy.reportLine(d, "stub_tool"))
                .as("the failure is said out loud, on every path")
                .contains("stub_tool")
                .contains("the policy exploded");
    }
}
