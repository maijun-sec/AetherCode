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
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419j (A10) — the two MODEL-SIDE hook kinds must actually fire.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@link Hook.Kind#PRE_MODEL_QUERY} and
 * {@link Hook.Kind#POST_STREAM_END} were <b>declared but never
 * dispatched</b>. The enum's own javadoc claimed the engine fired the
 * first "just before the chat client is invoked" and the second "after
 * every model response is fully consumed" — neither happened, so a
 * user who registered one of them in {@code settings.json} got
 * silence: no error, no log line, no event.
 *
 * <p>These tests drive the seam directly ({@link HookedChatClient}),
 * because that is where the two edges of a model call live.
 */
class HookedChatClientR419jTest {

    /** a chat client that replays a fixed event list. */
    private static ChatClient replay(String modelId, List<StreamEvent> events,
                                     AtomicBoolean called) {
        return new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                               List<Tool> tools) {
                if (called != null) called.set(true);
                return events.stream();
            }
            @Override public String modelId() { return modelId; }
        };
    }

    private static List<StreamEvent> sampleTurn() {
        return List.of(
                new StreamEvent.RunStart("r1", "m-1"),
                new StreamEvent.TextDelta("hello "),
                new StreamEvent.TextDelta("world"),
                new StreamEvent.ToolUseStart("t1", "file_read", Map.of("path", "/a")),
                new StreamEvent.RunEnd("tool_calls", List.of()));
    }

    private static Hook recording(Hook.Kind kind, AtomicReference<Hook.HookContext> sink) {
        return new Hook() {
            @Override public Kind kind() { return kind; }
            @Override public CompletableFuture<Outcome> run(HookContext ctx) {
                sink.set(ctx);
                return CompletableFuture.completedFuture(new Outcome.Continue());
            }
        };
    }

    @Test
    void preModelQueryHookSeesTheModelTheIterationAndTheMessages() {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        HookRegistry reg = new HookRegistry();
        reg.register(recording(Hook.Kind.PRE_MODEL_QUERY, seen));

        ChatClient c = new HookedChatClient(
                replay("m-1", sampleTurn(), null), reg, "sess-1");
        c.stream(List.of(Message.userText("hi")), "sys", List.of()).close();

        assertThat(seen.get()).as("PRE_MODEL_QUERY must be dispatched").isNotNull();
        assertThat(seen.get().sessionId()).isEqualTo("sess-1");
        assertThat(seen.get().modelId()).isEqualTo("m-1");
        assertThat(seen.get().iteration()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> msgs =
                (List<Map<String, Object>>) seen.get().toolInput().get("messages");
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0)).containsEntry("role", "USER");
        assertThat(msgs.get(0)).containsEntry("content", "hi");
    }

    @Test
    void theIterationCounterAdvancesPerCall() {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        HookRegistry reg = new HookRegistry();
        reg.register(recording(Hook.Kind.PRE_MODEL_QUERY, seen));

        ChatClient c = new HookedChatClient(
                replay("m-1", sampleTurn(), null), reg, "sess-1");
        c.stream(List.of(), "sys", List.of()).close();
        c.stream(List.of(), "sys", List.of()).close();

        assertThat(seen.get().iteration()).isEqualTo(2);
    }

    @Test
    void aBlockingHookStopsTheModelCallAndTheReasonTravels() {
        HookRegistry reg = new HookRegistry();
        reg.register(new Hook() {
            @Override public Kind kind() { return Kind.PRE_MODEL_QUERY; }
            @Override public CompletableFuture<Outcome> run(HookContext ctx) {
                return CompletableFuture.completedFuture(
                        new Outcome.Block("policy says no"));
            }
        });
        AtomicBoolean delegateCalled = new AtomicBoolean(false);

        ChatClient c = new HookedChatClient(
                replay("m-1", sampleTurn(), delegateCalled), reg, "sess-1");
        List<StreamEvent> out = c.stream(List.of(), "sys", List.of()).toList();

        assertThat(delegateCalled.get())
                .as("a refused model call must NOT reach the provider")
                .isFalse();
        assertThat(out).hasSize(1);
        assertThat(out.get(0)).isInstanceOf(StreamEvent.RunEnd.class);
        StreamEvent.RunEnd end = (StreamEvent.RunEnd) out.get(0);
        assertThat(end.stopReason())
                .as("the reason must travel — a refusal without a reason is unactionable")
                .contains("hook_blocked")
                .contains("policy says no");
        assertThat(end.bareKind()).isEqualTo("hook_blocked");
    }

    @Test
    void postStreamEndHookSeesTheModelTextAndTheToolCalls() {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        HookRegistry reg = new HookRegistry();
        reg.register(recording(Hook.Kind.POST_STREAM_END, seen));

        ChatClient c = new HookedChatClient(
                replay("m-1", sampleTurn(), null), reg, "sess-1");
        c.stream(List.of(), "sys", List.of()).toList();

        assertThat(seen.get()).as("POST_STREAM_END must be dispatched").isNotNull();
        assertThat(seen.get().modelText()).isEqualTo("hello world");
        assertThat(seen.get().toolCalls()).hasSize(1);
        assertThat(seen.get().toolCalls().get(0)).containsEntry("name", "file_read");
    }

    @Test
    void theEventsReachTheCallerUnchanged() {
        HookRegistry reg = new HookRegistry();
        ChatClient c = new HookedChatClient(
                replay("m-1", sampleTurn(), null), reg, "sess-1");
        List<StreamEvent> out = new ArrayList<>();
        c.stream(List.of(), "sys", List.of()).forEach(out::add);

        assertThat(out).hasSize(5);
        assertThat(out.get(1)).isInstanceOf(StreamEvent.TextDelta.class);
        assertThat(((StreamEvent.TextDelta) out.get(1)).text()).isEqualTo("hello ");
    }

    @Test
    void theWrapperStillReportsTheDelegateModelId() {
        HookedChatClient c = new HookedChatClient(
                replay("m-42", sampleTurn(), null), new HookRegistry(), "sess-1");
        assertThat(c.modelId()).isEqualTo("m-42");
        assertThat(c.delegate().modelId()).isEqualTo("m-42");
    }

    @Test
    void aMessageWithAToolBlockCarriesTheToolNameInTheSummary() {
        Message m = new Message(null,
                org.aethercode.core.message.Role.ASSISTANT,
                List.of(new ContentBlock.TextBlock("reading"),
                        new ContentBlock.ToolUseBlock("t1", "file_read", Map.of("path", "/a"))),
                null, Map.of());
        List<Map<String, Object>> rows = HookedChatClient.summarise(List.of(m));
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("content", "reading");
        assertThat(rows.get(0)).containsEntry("tools", List.of("file_read"));
    }
}
