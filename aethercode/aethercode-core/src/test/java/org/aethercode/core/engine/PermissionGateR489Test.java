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
 * R489: the permission judgement lives in ONE place, and this is that place.
 *
 * <p>★ WHY THIS TEST EXISTS ★ before R489 the judgement ("may this tool call
 * proceed?") was written out more than once: the engine's streaming executor
 * had one copy per observation path, and the spring-ai tool adapter had
 * another.  Two copies of one judgement are two answers to one question, and
 * when one of them is edited the other does not change -- and nothing goes
 * red.
 *
 * <p>★ WHAT IS PINNED HERE ★ the MEANING of the judgement, not its shape:
 *
 * <ul>
 *   <li>the policy is asked FIRST (a policy that answers Allow beats a
 *       tool that would have denied);</li>
 *   <li>a policy that takes no position falls through to the tool's own
 *       {@code checkPermissions}, while a policy that THROWS closes the
 *       mutating half (R494);</li>
 *   <li>a Deny stops the call and carries the message the model reads;</li>
 *   <li>an Ask stops the call and carries the question;</li>
 *   <li>an Allow may rewrite the input, and carries the user's note;</li>
 *   <li>a check that FAILS is an error, not a crash.</li>
 * </ul>
 *
 * <p>★ WHY THE FAILURE CASES ARE PINNED ★ the old inline judgement turned a
 * null verdict into a {@code NullPointerException} deep inside the
 * executor.  A shared judgement is the right place to make that impossible.
 *
 * <p>★ A MISSING {@code new} READS LIKE A MISSING METHOD ★ writing
 * {@code PermissionResult.Allow(Map.of())} without the {@code new} does not
 * compile, and the diagnostic it produces names a thing that does not exist:
 * "cannot find symbol: METHOD Allow(Map&lt;Object,Object&gt;), location:
 * interface PermissionResult".  There is no static method {@code Allow} on
 * that interface -- the reader is being told to look for a factory that was
 * never supposed to exist, while the real fault is one missing keyword three
 * characters earlier.  ★ So when javac reports a missing METHOD on a type
 * you know, read the call site before you go looking for the method.
 */
class PermissionGateR489Test {

    /** A tool whose own permission check answers a fixed verdict. */
    private static final class StubTool implements Tool {
        private final PermissionResult ownVerdict;
        private final RuntimeException ownFailure;
        final AtomicInteger ownChecks = new AtomicInteger(0);

        StubTool(PermissionResult ownVerdict) {
            this.ownVerdict = ownVerdict;
            this.ownFailure = null;
        }

        private StubTool(PermissionResult ownVerdict, RuntimeException ownFailure) {
            this.ownVerdict = ownVerdict;
            this.ownFailure = ownFailure;
        }

        /**
         * ★ A TOOL WHOSE OWN CHECK THROWS ★ it comes through a factory rather
         * than through a second one-argument constructor: two of those would
         * make {@code new StubTool(null)} ambiguous, and an ambiguous call is
         * a compile error in the reader's face.
         */
        static StubTool failing(RuntimeException ownFailure) {
            return new StubTool(null, ownFailure);
        }

        @Override public String name() { return "stub_tool"; }
        @Override public String description() { return "a stub"; }
        @Override public Map<String, Object> inputSchema() { return Map.of(); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            ownChecks.incrementAndGet();
            if (ownFailure != null) {
                throw ownFailure;
            }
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

    @Test
    void thePolicyIsAskedFirstAndItsAllowBeatsTheToolsOwnDeny() {
        StubTool tool = new StubTool(PermissionResult.Deny.of("the tool says no"));
        PermissionPolicy policy = (t, input, c) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of("x", 1)));

        PermissionGate.Decision d =
                PermissionGate.evaluate(policy, tool, Map.of("path", "/tmp/a"), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.ALLOW);
        assertThat(d.updatedInput()).containsEntry("x", 1);
        assertThat(tool.ownChecks.get())
                .as("the policy answered, so the tool must not be asked")
                .isZero();
    }

    @Test
    void aPolicyThatTakesNoPositionFallsThroughToTheToolsOwnCheck() {
        StubTool tool = new StubTool(PermissionResult.Deny.of("the tool says no"));
        PermissionPolicy silent = (t, input, c) -> CompletableFuture.completedFuture(null);

        PermissionGate.Decision d = PermissionGate.evaluate(silent, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.DENY);
        assertThat(d.message()).isEqualTo("the tool says no");
        assertThat(tool.ownChecks.get()).isEqualTo(1);
    }

    @Test
    void aPolicyThatThrowsIsNotNoPositionAndTheErrorIsCarried() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()));
        PermissionPolicy throwing = (t, input, c) -> {
            throw new IllegalStateException("the policy exploded");
        };

        PermissionGate.Decision d = PermissionGate.evaluate(throwing, tool, Map.of(), ctx());

        // ★ R494: the stub tool does not declare itself read-only, so it is a
        //   mutating call -- and a broken policy must not become an allow.
        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.DENY);
        assertThat(d.message())
                .as("the refusal must say what to do about it")
                .contains("fix the permission configuration");
        assertThat(d.policyError())
                .as("the caller has to be able to log why the policy was skipped")
                .isNotNull();
        assertThat(d.policyError().getMessage()).contains("exploded");
        assertThat(tool.ownChecks.get())
                .as("the tool's own check must not be consulted -- it mostly allows")
                .isZero();
    }

    @Test
    void aDenyStopsTheCallAndCarriesTheMessage() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()));
        PermissionPolicy denying = PermissionPolicy.denyAll();

        PermissionGate.Decision d = PermissionGate.evaluate(denying, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.DENY);
        assertThat(d.message()).contains("denied by policy");
        assertThat(d.allowed()).isFalse();
    }

    @Test
    void anAskStopsTheCallAndCarriesTheQuestion() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()));
        PermissionPolicy asking = (t, input, c) -> CompletableFuture.completedFuture(
                new PermissionResult.Ask("may I?", Map.of("yes", "no")));

        PermissionGate.Decision d = PermissionGate.evaluate(asking, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.ASK);
        assertThat(d.message()).isEqualTo("may I?");
        assertThat(d.options()).containsEntry("yes", "no");
    }

    @Test
    void anAllowMayRewriteTheInputAndCarriesTheNote() {
        StubTool tool = new StubTool(new PermissionResult.Allow(Map.of()));
        Map<String, Object> rewritten = Map.of("path", "/tmp/rewritten");
        PermissionPolicy rewriting = (t, input, c) -> CompletableFuture.completedFuture(
                new PermissionResult.Allow(rewritten, "write to /tmp first"));

        PermissionGate.Decision d = PermissionGate.evaluate(rewriting, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.ALLOW);
        assertThat(d.updatedInput()).isEqualTo(rewritten);
        assertThat(d.note()).isEqualTo("write to /tmp first");
    }

    @Test
    void aToolsOwnCheckThatThrowsIsAnErrorNotACrash() {
        StubTool tool = StubTool.failing(new IllegalStateException("the tool's check exploded"));

        PermissionGate.Decision d = PermissionGate.evaluate(null, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.ERROR);
        assertThat(d.toolCheckError()).isNotNull();
        assertThat(d.toolCheckError().getMessage()).contains("exploded");
    }

    @Test
    void aNullVerdictIsAnErrorNotACrash() {
        // ★ THE OLD INLINE JUDGEMENT CRASHED HERE ★ a tool whose own check
        // answered nothing left the executor with a null verdict, and the
        // cast to Allow threw a NullPointerException inside the engine.
        StubTool tool = new StubTool(null);

        PermissionGate.Decision d = PermissionGate.evaluate(null, tool, Map.of(), ctx());

        assertThat(d.kind()).isEqualTo(PermissionGate.Kind.ERROR);
        assertThat(d.toolCheckError()).isNotNull();
    }
}
