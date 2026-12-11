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
 * R507 - what a hook that OVERRUNS actually does, measured instead of
 * described.
 *
 * <p>★ WHY THIS TEST EXISTS ★ the class javadoc of {@link HookRegistry}
 * used to claim that an overrunning hook's future "is cancelled so its
 * result is discarded". Nothing cancels it: {@code
 * CompletableFuture.get(timeout, unit)} throws a {@code TimeoutException}
 * and leaves the future alone, and the hooks module cancels nothing at
 * all. => ★ **"abandoned" and "cancelled" are two different promises** -
 * one says "we stop waiting", the other says "the work stops too" - and
 * only the first one is true.
 *
 * <p>★ AND THE OTHER HALF IS THE CHAIN ★ the peer blog withdrew its
 * claim that the two javadoc sentences contradicted each other, on the
 * reading that the first one is about the HOOK and the second about the
 * CALL. That reading does not survive the code: when a kind that can
 * refuse times out, {@link HookRegistry#runAll} returns the {@code Block}
 * from inside the loop, so the hooks after it never run. => ★ the chain
 * CONTINUES only in the skip case; in the refuse case it STOPS. These
 * tests pin that, so the wording cannot be argued back and forth.
 */
class HookRegistryR507Test {

    /** a hook whose verdict is under the test's control: it never
     *  answers until the test completes the gate. */
    private static final class GatedHook implements Hook {
        private final Kind kind;
        private final CompletableFuture<Outcome> gate;
        final AtomicInteger runs = new AtomicInteger();

        GatedHook(Kind kind, CompletableFuture<Outcome> gate) {
            this.kind = kind;
            this.gate = gate;
        }

        @Override public Kind kind() { return kind; }

        @Override
        public CompletableFuture<Outcome> run(HookContext ctx) {
            runs.incrementAndGet();
            return gate;
        }
    }

    /** a hook that answers at once and records that it ran. */
    private static Hook answeringHook(Hook.Kind kind, AtomicInteger ran) {
        return new Hook() {
            @Override public Kind kind() { return kind; }
            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                ran.incrementAndGet();
                return CompletableFuture.completedFuture(new Outcome.Continue());
            }
        };
    }

    @Test
    void theChainStopsWhenARefusingKindTimesOut() {
        AtomicInteger later = new AtomicInteger();
        HookRegistry r = new HookRegistry().timeoutMs(150);
        r.register(new GatedHook(Hook.Kind.PRE_TOOL_USE, new CompletableFuture<>()));
        r.register(answeringHook(Hook.Kind.PRE_TOOL_USE, later));

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(later.get())
                .as("the chain STOPS at the refusal - the hooks after it are not run")
                .isZero();
    }

    @Test
    void theChainContinuesWhenTheKindHasNothingToRefuse() {
        AtomicInteger later = new AtomicInteger();
        HookRegistry r = new HookRegistry().timeoutMs(150);
        r.register(new GatedHook(Hook.Kind.POST_TOOL_USE, new CompletableFuture<>()));
        r.register(answeringHook(Hook.Kind.POST_TOOL_USE, later));

        Hook.Outcome o = r.runAll(Hook.Kind.POST_TOOL_USE,
                Hook.HookContext.forPost("s", "bash", Map.of(),
                        org.aethercode.core.tool.Tool.ToolResult.of("done"))).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Continue.class);
        assertThat(later.get())
                .as("a kind with nothing to refuse is SKIPPED, and the chain continues")
                .isEqualTo(1);
    }

    @Test
    void theOverrunningHooksWorkIsNotCancelled() {
        CompletableFuture<Hook.Outcome> gate = new CompletableFuture<>();
        GatedHook hanging = new GatedHook(Hook.Kind.PRE_TOOL_USE, gate);
        HookRegistry r = new HookRegistry().timeoutMs(150);
        r.register(hanging);

        long start = System.currentTimeMillis();
        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of())).join();
        long elapsed = System.currentTimeMillis() - start;

        assertThat(elapsed)
                .as("the registry stops WAITING at the deadline")
                .isLessThan(5_000L);
        assertThat(hanging.runs.get())
                .as("the hook WAS consulted - it just did not answer in time")
                .isEqualTo(1);
        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(gate.isCancelled())
                .as("the registry does NOT cancel the hook's work - 'abandoned' means "
                        + "'we stop waiting', not 'the work stops'")
                .isFalse();
        assertThat(gate.isDone())
                .as("the hook's own work is still in flight after the deadline")
                .isFalse();
    }

    @Test
    void aLateVerdictFromAnOverrunningHookIsDiscarded() {
        CompletableFuture<Hook.Outcome> gate = new CompletableFuture<>();
        HookRegistry r = new HookRegistry().timeoutMs(120).failClosed(false);
        r.register(new GatedHook(Hook.Kind.PRE_TOOL_USE, gate));

        CompletableFuture<Hook.Outcome> chain = r.runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s", "bash", Map.of()));

        assertThat(chain.join())
                .as("fail-open: the timed-out hook is skipped")
                .isInstanceOf(Hook.Outcome.Continue.class);

        gate.complete(new Hook.Outcome.Block("late veto"));

        assertThat(chain.join())
                .as("the chain's answer was decided at the deadline - a verdict that "
                        + "arrives later is discarded")
                .isInstanceOf(Hook.Outcome.Continue.class);
    }
}
