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

package org.aethercode.hooks;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419g — a hook may not hang the turn, and it may fail CLOSED.
 *
 * <p>★ WHAT WAS BROKEN ★ {@code HookRegistry.runAll} did
 * {@code h.run(ctx).join()}: no deadline, no failure policy.
 * A hook that never returned hung the tool call forever — the
 * dispatch thread waits on it, so the turn stopped with no error
 * and no timeout. And a hook that THREW was caught by
 * {@code StreamingToolExecutor}, logged, and the call
 * <b>continued</b>: the guardrail layer failed OPEN by
 * construction, so a guardrail could be disabled by making it
 * slow (or by making it crash).
 *
 * <p>★ THE RULES THIS TEST PINS ★
 * <ul>
 *   <li>one hook that overruns the deadline is abandoned — the
 *       chain does NOT wait for it;</li>
 *   <li>the deadline is PER HOOK, not per chain;</li>
 *   <li>a hook that cannot be consulted REFUSES the call
 *       (fail-closed, the default);</li>
 *   <li>fail-open is available as an explicit switch, and it
 *       restores the old behaviour;</li>
 *   <li>a POST hook that fails does NOT refuse anything — a
 *       result that already exists has no action to refuse.</li>
 * </ul>
 */
class HookRegistryR419gTest {

    private static Hook hangingHook(Hook.Kind kind) {
        return new Hook() {
            @Override public Kind kind() { return kind; }
            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                // never completes
                return new CompletableFuture<>();
            }
        };
    }

    private static Hook throwingHook(Hook.Kind kind) {
        return new Hook() {
            @Override public Kind kind() { return kind; }
            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                throw new IllegalStateException("boom");
            }
        };
    }

    @Test
    void aHookThatNeverReturnsIsAbandonedAtTheDeadline() {
        HookRegistry r = new HookRegistry().timeoutMs(150);
        r.register(hangingHook(Hook.Kind.PRE_TOOL_USE));

        long start = System.currentTimeMillis();
        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();
        long elapsed = System.currentTimeMillis() - start;

        assertThat(elapsed)
                .as("the chain must not wait for a hook that never returns")
                .isLessThan(5_000L);
        // fail-closed: a guardrail that could not answer refuses the call
        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) o).reason())
                .as("the refusal must say WHY — the model can act on it")
                .contains("timed out");
    }

    @Test
    void theDeadlineIsPerHookNotPerChain() {
        AtomicInteger ran = new AtomicInteger();
        Hook slow = new Hook() {
            @Override public Kind kind() { return Hook.Kind.PRE_TOOL_USE; }
            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                ran.incrementAndGet();
                try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                return CompletableFuture.completedFuture(new Outcome.Continue());
            }
        };
        HookRegistry r = new HookRegistry().timeoutMs(1_000);
        r.register(slow);
        r.register(slow);

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(ran.get())
                .as("each hook gets its own deadline — two slow hooks both run")
                .isEqualTo(2);
        assertThat(o).isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void aThrowingPreHookRefusesTheCallWhenFailClosed() {
        HookRegistry r = new HookRegistry();
        assertThat(r.failClosed()).as("fail-closed is the default").isTrue();
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) o).reason()).contains("boom");
    }

    @Test
    void aThrowingPreHookIsSkippedWhenFailOpen() {
        HookRegistry r = new HookRegistry().failClosed(false);
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void aThrowingPostHookNeverBlocksTheResult() {
        // a post hook observes or mutates a result that ALREADY
        // EXISTS — there is no action to refuse, so failing it
        // must not turn the tool's own result into a refusal.
        for (boolean failClosed : new boolean[]{true, false}) {
            HookRegistry r = new HookRegistry().failClosed(failClosed);
            r.register(throwingHook(Hook.Kind.POST_TOOL_USE));

            Hook.Outcome o = r.runAll(Hook.Kind.POST_TOOL_USE,
                    Hook.HookContext.forPost("s", "bash", Map.of(),
                            org.aethercode.core.tool.Tool.ToolResult.of("done"))).join();

            assertThat(o)
                    .as("failClosed=" + failClosed)
                    .isInstanceOf(Hook.Outcome.Continue.class);
        }
    }

    @Test
    void aHookThatThrowsSynchronouslyIsAlsoContained() {
        // the hook throws BEFORE returning a future — the
        // registry must contain that too.
        HookRegistry r = new HookRegistry();
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
    }

    @Test
    void theLaterHooksStillRunWhenAnEarlierOneFailsOpen() {
        AtomicInteger ran = new AtomicInteger();
        HookRegistry r = new HookRegistry().failClosed(false);
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));
        r.register(new Hook() {
            @Override public Kind kind() { return Hook.Kind.PRE_TOOL_USE; }
            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                ran.incrementAndGet();
                return CompletableFuture.completedFuture(new Outcome.Continue());
            }
        });

        r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(ran.get())
                .as("fail-open skips the failed hook, it does not stop the chain")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // the bridge — what the executor actually calls
    // ------------------------------------------------------------------

    private static org.aethercode.core.tool.Tool aTool(String name) {
        return org.aethercode.core.tool.Tools.build(new org.aethercode.core.tool.ToolDef(
                name, name, Map.of("type", "object", "properties", Map.of()),
                (input, ctx) -> java.util.concurrent.CompletableFuture
                        .completedFuture(org.aethercode.core.tool.Tool.ToolResult.of("done"))));
    }

    private static org.aethercode.core.app.AppState state() {
        return new org.aethercode.core.app.AppState("s1", java.nio.file.Path.of(""));
    }

    @Test
    void theBridgeRefusesTheCallWhenAHookCouldNotBeConsulted() {
        HookRegistry r = new HookRegistry();
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));
        var bridge = Hooks.asPreBridge(r);

        var o = bridge.runWithOutcome(
                org.aethercode.core.engine.StreamingToolExecutor.HookBridge.Phase.PRE,
                aTool("bash"), "call-1", Map.of(), null, state());

        assertThat(o.verdict())
                .isEqualTo(org.aethercode.core.engine.StreamingToolExecutor.HookBridge.Verdict.BLOCK);
        assertThat(o.reason()).contains("boom");
    }

    @Test
    void theBridgeLetsTheCallThroughWhenFailOpen() {
        HookRegistry r = new HookRegistry().failClosed(false);
        r.register(throwingHook(Hook.Kind.PRE_TOOL_USE));
        var bridge = Hooks.asPreBridge(r);

        var o = bridge.runWithOutcome(
                org.aethercode.core.engine.StreamingToolExecutor.HookBridge.Phase.PRE,
                aTool("bash"), "call-1", Map.of(), null, state());

        assertThat(o.verdict())
                .isEqualTo(org.aethercode.core.engine.StreamingToolExecutor.HookBridge.Verdict.CONTINUE);
    }
}
