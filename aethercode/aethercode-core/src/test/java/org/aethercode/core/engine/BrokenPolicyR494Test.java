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
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.AbstractLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * R494: the broken-policy refusal, its reason and its log line.
 */
class BrokenPolicyR494Test {

    private static final class StubTool implements Tool {
        private final boolean readOnly;

        StubTool(boolean readOnly) {
            this.readOnly = readOnly;
        }

        @Override public String name() { return "stub_tool"; }
        @Override public String description() { return "a stub"; }
        @Override public Map<String, Object> inputSchema() { return Map.of(); }
        @Override public boolean isReadOnly(Map<String, Object> input) { return readOnly; }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new ToolResult("ok"));
        }
    }

    @Test
    void theMutatingHalfIsTheHalfThatIsClosed() {
        assertThat(BrokenPolicy.closes(new StubTool(false), Map.of()))
                .as("a tool that does not declare itself read-only can have "
                        + "side effects -- that is the half that gets closed")
                .isTrue();
        assertThat(BrokenPolicy.closes(new StubTool(true), Map.of()))
                .as("a read-only call is not the mutating half")
                .isFalse();
        assertThat(BrokenPolicy.closes(null, Map.of()))
                .as("no tool means no side effects")
                .isFalse();
    }

    @Test
    void theReasonSaysWhatToDoAboutIt() {
        String reason = BrokenPolicy.message(new StubTool(false),
                new IllegalStateException("the policy exploded"));

        assertThat(reason)
                .contains("stub_tool")
                .contains("the policy exploded")
                .contains("fix the permission configuration");
    }

    /**
     * ★ A LOGGER WE OWN ★ the core module's tests do not use Mockito: the
     * inline mock maker cannot initialise on this JDK, and the core module
     * has no test that mocks anything.  So the logger here is a tiny
     * recorder -- it remembers the LEVEL of every call, which is exactly
     * what this test is about.
     */
    private static final class RecordingLogger extends AbstractLogger {
        final List<Level> levels = new ArrayList<>();
        final List<Throwable> throwables = new ArrayList<>();

        @Override
        protected String getFullyQualifiedCallerName() {
            return BrokenPolicyR494Test.class.getName();
        }

        @Override
        protected void handleNormalizedLoggingCall(Level level,
                                                   Marker marker,
                                                   String messagePattern,
                                                   Object[] arguments,
                                                   Throwable throwable) {
            levels.add(level);
            throwables.add(throwable);
        }

        // ★ THE ENABLED-VARIANTS ★ AbstractLogger implements neither the
        //   plain isXxxEnabled() ones nor the Marker-taking ones.
        @Override public boolean isTraceEnabled() { return true; }
        @Override public boolean isDebugEnabled() { return true; }
        @Override public boolean isInfoEnabled() { return true; }
        @Override public boolean isWarnEnabled() { return true; }
        @Override public boolean isErrorEnabled() { return true; }
        @Override public boolean isTraceEnabled(Marker m) { return true; }
        @Override public boolean isDebugEnabled(Marker m) { return true; }
        @Override public boolean isInfoEnabled(Marker m) { return true; }
        @Override public boolean isWarnEnabled(Marker m) { return true; }
        @Override public boolean isErrorEnabled(Marker m) { return true; }
    }

    @Test
    void theFailureIsLoggedAtErrorAndNotAtWarn() {
        RecordingLogger log = new RecordingLogger();
        PermissionGate.Decision d = PermissionGate.Decision.deny(
                "refused", new IllegalStateException("the policy exploded"));

        BrokenPolicy.report(d, "stub_tool", log);

        assertThat(log.levels)
                .as("a broken permission layer that only warns is a broken "
                        + "permission layer nobody sees")
                .containsExactly(Level.ERROR);
        assertThat(log.throwables)
                .as("the failure rides along, so the log line can be read")
                .hasSize(1);
        assertThat(log.throwables.get(0)).isNotNull();
    }

    @Test
    void reportingIsSilentWhenThereWasNoFailure() {
        RecordingLogger log = new RecordingLogger();
        PermissionGate.Decision fine = PermissionGate.Decision.allow(Map.of(), null);

        BrokenPolicy.report(fine, "stub_tool", log);
        BrokenPolicy.report(null, "stub_tool", log);

        assertThat(log.levels)
                .as("there was no failure, so there is nothing to say")
                .isEmpty();
        assertThatCode(() -> BrokenPolicy.report(fine, "stub_tool", null))
                .doesNotThrowAnyException();
    }
}
