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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R502 (H3) -- the table that says which hook kinds have an action to
 * refuse, and the two readers that must agree.
 *
 * <h2>THE DEFECT THIS PINS</h2>
 * <p>{@code HookRegistry} keeps a table of the kinds whose failure may be
 * refused. The tool side read it; the MODEL side did not: the bridge in
 * {@code HookedChatClient} answered "the chain could not be consulted"
 * with a plain Continue whatever the table said -- and the table itself
 * listed {@code PRE_MODEL_QUERY} as "there is nothing to refuse" while
 * the same class's {@code stream} already refused it. Two readings of one
 * fact.
 *
 * <p>The consequence was not cosmetic. A {@code PRE_MODEL_QUERY} hook
 * that threw or overran was SKIPPED (fail-open) even with fail-closed on,
 * so a guardrail could be switched off by making it slow: the model was
 * called, the turn looked normal, and the only trace was a log line the
 * user never sees.
 *
 * <h2>THE RULES THIS TEST PINS</h2>
 * <ul>
 *   <li>the table is ONE list, and both readers read it;</li>
 *   <li>a PRE_MODEL_QUERY hook that throws or overruns REFUSES the model
 *       call when fail-closed is on -- the model is not called and the
 *       reason travels;</li>
 *   <li>fail-open stays available and restores the old behaviour;</li>
 *   <li>a kind with nothing to refuse still lets the call through --
 *       refusing there would turn one failed log hook into a failed
 *       turn.</li>
 * </ul>
 */
class HookedChatClientR502Test {

    /** a chat client that replays a fixed event list. */
    private static ChatClient replay(AtomicBoolean called) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                if (called != null) called.set(true);
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", "m-1"),
                        new StreamEvent.RunEnd("done", List.of()));
            }

            @Override
            public String modelId() {
                return "m-1";
            }
        };
    }

    /** a hook of the given kind that throws. */
    private static Hook throwing(Hook.Kind kind) {
        return new Hook() {
            @Override
            public Kind kind() {
                return kind;
            }

            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                throw new IllegalStateException("hook is broken");
            }
        };
    }

    /** a hook of the given kind that never returns in time. */
    private static Hook overrunning(Hook.Kind kind) {
        return new Hook() {
            @Override
            public Kind kind() {
                return kind;
            }

            @Override
            public CompletableFuture<Outcome> run(HookContext ctx) {
                return new CompletableFuture<Outcome>() {
                    // never completed
                };
            }
        };
    }

    /** a registry whose chain cannot be consulted for ONE kind. */
    private static final class UnconsultableRegistry extends HookRegistry {
        private final Hook.Kind only;

        UnconsultableRegistry(Hook.Kind only) {
            this.only = only;
        }

        @Override
        public CompletableFuture<Hook.Outcome> runAll(Hook.Kind kind, Hook.HookContext ctx) {
            if (kind == only) {
                throw new IllegalStateException("the chain could not be consulted");
            }
            return super.runAll(kind, ctx);
        }
    }

    @Test
    void theTableListsTheKindsThatHaveAnActionToRefuse() {
        assertThat(HookRegistry.canRefuse(Hook.Kind.PRE_TOOL_USE))
                .as("a tool call that has not run yet can be refused")
                .isTrue();
        assertThat(HookRegistry.canRefuse(Hook.Kind.USER_PROMPT_SUBMIT))
                .as("a prompt that is not accepted means the model is never called")
                .isTrue();
        assertThat(HookRegistry.canRefuse(Hook.Kind.PRE_MODEL_QUERY))
                .as("the bridge refuses a blocked model call, so this kind HAS an "
                        + "action to refuse -- the table and the consumer must say "
                        + "the same thing")
                .isTrue();

        assertThat(HookRegistry.canRefuse(Hook.Kind.POST_TOOL_USE))
                .as("the tool already ran: refusing here would turn one failed log "
                        + "hook into a failed tool")
                .isFalse();
        assertThat(HookRegistry.canRefuse(Hook.Kind.POST_STREAM_END)).isFalse();
        assertThat(HookRegistry.canRefuse(Hook.Kind.SESSION_IDLE)).isFalse();
        assertThat(HookRegistry.canRefuse(Hook.Kind.STOP)).isFalse();
    }

    @Test
    void aThrowingPreModelQueryHookRefusesTheModelCallWhenFailClosed() {
        HookRegistry reg = new HookRegistry();
        reg.register(throwing(Hook.Kind.PRE_MODEL_QUERY));
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("a guardrail that cannot answer must not wave the call through")
                .isFalse();
        assertThat(out).hasSize(1);
        assertThat(out.get(0)).isInstanceOf(StreamEvent.RunEnd.class);
        StreamEvent.RunEnd end = (StreamEvent.RunEnd) out.get(0);
        assertThat(end.stopReason())
                .as("the reason must travel -- a refusal without a reason is unactionable")
                .contains("hook_blocked")
                .contains("hook is broken");
        assertThat(end.bareKind()).isEqualTo("hook_blocked");
    }

    @Test
    void anOverrunningPreModelQueryHookRefusesTheModelCallWhenFailClosed() {
        HookRegistry reg = new HookRegistry();
        reg.timeoutMs(50L);
        reg.register(overrunning(Hook.Kind.PRE_MODEL_QUERY));
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("a slow guardrail must not be a way to switch it off")
                .isFalse();
        assertThat(out).hasSize(1);
        assertThat(((StreamEvent.RunEnd) out.get(0)).stopReason())
                .contains("hook_blocked")
                .contains("timed out");
    }

    @Test
    void aThrowingPreModelQueryHookIsSkippedWhenFailOpen() {
        HookRegistry reg = new HookRegistry();
        reg.failClosed(false);
        reg.register(throwing(Hook.Kind.PRE_MODEL_QUERY));
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("fail-open is the explicit escape hatch and must still work")
                .isTrue();
        assertThat(out).isNotEmpty();
        assertThat(out.get(out.size() - 1)).isInstanceOf(StreamEvent.RunEnd.class);
        assertThat(((StreamEvent.RunEnd) out.get(out.size() - 1)).stopReason())
                .as("a fail-open turn must not claim to have been blocked")
                .doesNotContain("hook_blocked");
    }

    @Test
    void aChainThatCannotBeConsultedRefusesTheModelCallWhenFailClosed() {
        HookRegistry reg = new UnconsultableRegistry(Hook.Kind.PRE_MODEL_QUERY);
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("the bridge must read the same table the registry reads")
                .isFalse();
        assertThat(out).hasSize(1);
        assertThat(((StreamEvent.RunEnd) out.get(0)).stopReason())
                .contains("hook_blocked")
                .contains("could not be consulted");
    }

    @Test
    void aChainThatCannotBeConsultedLetsTheCallThroughWhenFailOpen() {
        HookRegistry reg = new UnconsultableRegistry(Hook.Kind.PRE_MODEL_QUERY);
        reg.failClosed(false);
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get()).isTrue();
        assertThat(out.get(out.size() - 1)).isInstanceOf(StreamEvent.RunEnd.class);
        assertThat(((StreamEvent.RunEnd) out.get(out.size() - 1)).stopReason())
                .doesNotContain("hook_blocked");
    }

    @Test
    void aKindWithNothingToRefuseStillLetsTheCallThrough() {
        // POST_STREAM_END fires after the response is consumed: there is no
        // action left to refuse, so a broken chain there must not turn the
        // turn into a refusal.
        HookRegistry reg = new UnconsultableRegistry(Hook.Kind.POST_STREAM_END);
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(replay(delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("refusing a kind with nothing to refuse would be a new defect")
                .isTrue();
        assertThat(out.get(out.size() - 1)).isInstanceOf(StreamEvent.RunEnd.class);
        assertThat(((StreamEvent.RunEnd) out.get(out.size() - 1)).stopReason())
                .doesNotContain("hook_blocked");
    }

    @Test
    void theToolSideAndTheModelSideReadTheSameTable() {
        // The tool side already refused a PRE_TOOL_USE chain failure
        // (HookRegistryR419gTest). The model side now refuses a
        // PRE_MODEL_QUERY chain failure for the same reason. If the two
        // sides ever drift apart again, one of these two assertions
        // stops holding -- that is the point of this test.
        assertThat(HookRegistry.canRefuse(Hook.Kind.PRE_TOOL_USE)).isTrue();
        assertThat(HookRegistry.canRefuse(Hook.Kind.PRE_MODEL_QUERY)).isTrue();
        assertThat(HookRegistry.canRefuse(Hook.Kind.POST_TOOL_USE)).isFalse();
    }
}
