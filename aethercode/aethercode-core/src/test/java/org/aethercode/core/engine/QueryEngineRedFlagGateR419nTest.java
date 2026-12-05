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

import org.aethercode.core.app.AppState;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419n (B7): THE RED-FLAG GATE — a malformed model response is
 * DISCARDED and the model is asked again (MAKER, arXiv:2511.09030).
 *
 * <p>Before this round {@code RedFlagDetector} existed but nothing
 * consulted it: it was a passive tool the model could CALL. These
 * cases pin the engine-side contract:
 * <ul>
 *   <li>a rejected response is NOT committed to the transcript,</li>
 *   <li>its text never reaches the consumer,</li>
 *   <li>its tool calls are NOT executed,</li>
 *   <li>the model is asked again, and the resample budget is BOUNDED.</li>
 * </ul>
 *
 * <p>★ WHY THE EVENTS ARE DEFERRED ★ the gate can only judge a
 * complete response, and a stream cannot be retracted — so the text
 * and the tool announcements are held back until the gate has seen
 * the whole response. Without that, "discard" would be cosmetic: the
 * bad text would already be on the user's screen.
 */
class QueryEngineRedFlagGateR419nTest {

    /** a gate that rejects any text containing the marker. */
    private static ResponseQualityGate rejectMarker(String marker) {
        return text -> text != null && text.contains(marker)
                ? "marker:" + marker
                : null;
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void rejectedResponseIsDiscardedAndResampled() {
        AtomicInteger llmCalls = new AtomicInteger();
        ChatClient badThenGood = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = llmCalls.incrementAndGet();
                String text = (n == 1) ? "GARBAGE response" : "a good answer";
                return Stream.of(
                        new StreamEvent.RunStart("r" + n, "m"),
                        new StreamEvent.TextDelta(text),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock(text))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, badThenGood);
        engine.setResponseQualityGate(rejectMarker("GARBAGE"));

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertEquals(2, llmCalls.get(), "a rejected response must be resampled exactly once");
        String all = textOf(events);
        assertFalse(all.contains("GARBAGE"),
                "the discarded response must never reach the consumer: " + all);
        assertTrue(all.contains("a good answer"),
                "the resampled response must reach the consumer: " + all);
        assertTrue(events.stream().anyMatch(e ->
                        e instanceof StreamEvent.SideNote s && "red_flag_discard".equals(s.kind())),
                "the discard must be announced: " + all);
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void discardedResponseIsNotCommittedToTheTranscript() {
        AtomicInteger llmCalls = new AtomicInteger();
        ChatClient badThenGood = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = llmCalls.incrementAndGet();
                String text = (n == 1) ? "GARBAGE response" : "a good answer";
                return Stream.of(
                        new StreamEvent.RunStart("r" + n, "m"),
                        new StreamEvent.TextDelta(text),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock(text))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, badThenGood);
        engine.setResponseQualityGate(rejectMarker("GARBAGE"));

        engine.query("hi").forEach(e -> { });

        for (Message m : state.transcript()) {
            if (m.role() != Role.ASSISTANT) continue;
            for (ContentBlock b : m.content()) {
                if (b instanceof ContentBlock.TextBlock t) {
                    assertFalse(t.text().contains("GARBAGE"),
                            "the discarded response must not be in the transcript: " + t.text());
                }
            }
        }
        boolean committed = state.transcript().stream()
                .filter(m -> m.role() == Role.ASSISTANT)
                .anyMatch(m -> m.content().stream()
                        .anyMatch(b -> b instanceof ContentBlock.TextBlock t && t.text().contains("a good answer")));
        assertTrue(committed, "the resampled response must be committed to the transcript");
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void toolCallsOfADiscardedResponseAreNotExecuted() {
        AtomicInteger llmCalls = new AtomicInteger();
        AtomicInteger toolRuns = new AtomicInteger();
        ChatClient badToolThenGood = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = llmCalls.incrementAndGet();
                if (n == 1) {
                    // a response that is BOTH malformed prose AND a tool call
                    return Stream.of(
                            new StreamEvent.RunStart("r1", "m"),
                            new StreamEvent.TextDelta("GARBAGE"),
                            new StreamEvent.ToolUseStart("t1", "bash", Map.of("cmd", "ls")),
                            new StreamEvent.RunEnd("tool_use", List.of(
                                    new ContentBlock.TextBlock("GARBAGE"),
                                    new ContentBlock.ToolUseBlock("t1", "bash", Map.of("cmd", "ls")))));
                }
                return Stream.of(
                        new StreamEvent.RunStart("r2", "m"),
                        new StreamEvent.TextDelta("done"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, badToolThenGood, toolRuns);
        engine.setResponseQualityGate(rejectMarker("GARBAGE"));

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertEquals(0, toolRuns.get(),
                "the tool calls of a discarded response must NOT be executed");
        assertEquals(2, llmCalls.get(), "the turn must be resampled");
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void resampleBudgetIsBoundedAndTheResponseIsThenKept() {
        AtomicInteger llmCalls = new AtomicInteger();
        ChatClient alwaysBad = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = llmCalls.incrementAndGet();
                return Stream.of(
                        new StreamEvent.RunStart("r" + n, "m"),
                        new StreamEvent.TextDelta("GARBAGE"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("GARBAGE"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, alwaysBad);
        engine.setResponseQualityGate(rejectMarker("GARBAGE"));
        engine.setMaxResamples(1);

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertEquals(2, llmCalls.get(),
                "the resample budget must be bounded (1 initial + 1 resample)");
        assertTrue(events.stream().anyMatch(e ->
                        e instanceof StreamEvent.SideNote s && "red_flag_accepted".equals(s.kind())),
                "keeping a flagged response must be announced, not silent: " + textOf(events));
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void errorTurnsAreNotJudgedByTheGate() {
        AtomicInteger llmCalls = new AtomicInteger();
        ChatClient failing = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                llmCalls.incrementAndGet();
                return Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.RunEnd("error: RuntimeException: boom", List.of()));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, failing);
        engine.setResponseQualityGate(text -> "always reject");

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertEquals(1, llmCalls.get(),
                "a transport failure must not be resampled as a 'quality' problem");
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void toolOnlyTurnsAreNotJudgedByTheGate() {
        AtomicInteger llmCalls = new AtomicInteger();
        AtomicInteger toolRuns = new AtomicInteger();
        ChatClient toolThenDone = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = llmCalls.incrementAndGet();
                if (n == 1) {
                    // a turn that asks for tools and says NOTHING is normal
                    return Stream.of(
                            new StreamEvent.RunStart("r1", "m"),
                            new StreamEvent.ToolUseStart("t1", "bash", Map.of("cmd", "ls")),
                            new StreamEvent.RunEnd("tool_use", List.of(
                                    new ContentBlock.ToolUseBlock("t1", "bash", Map.of("cmd", "ls")))));
                }
                return Stream.of(
                        new StreamEvent.RunStart("r2", "m"),
                        new StreamEvent.TextDelta("done"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, toolThenDone, toolRuns);
        // The gate rejects everything EXCEPT the exact follow-up text:
        // so the only way the tool-only turn survives is that the engine
        // did not judge it at all.
        engine.setResponseQualityGate(text -> "done".equals(text) ? null : "always reject");

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertEquals(1, toolRuns.get(), "the tool of a tool-only turn must still run");
        assertEquals(2, llmCalls.get(),
                "the tool-only turn must not be resampled (the second call is the follow-up turn)");
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void acceptedResponseIsReleasedAfterTheGateHasSeenIt() {
        ChatClient ok = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                return Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.TextDelta("hello"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("hello"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, ok);
        engine.setResponseQualityGate(rejectMarker("GARBAGE"));

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertTrue(textOf(events).contains("hello"),
                "an accepted response must still be delivered: " + textOf(events));
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void aBrokenGateNeverBreaksTheTurn() {
        ChatClient ok = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                return Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.TextDelta("hello"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("hello"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, ok);
        engine.setResponseQualityGate(text -> { throw new IllegalStateException("gate is broken"); });

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        assertTrue(textOf(events).contains("hello"),
                "a broken gate must not swallow the response: " + textOf(events));
        assertTrue(events.get(events.size() - 1) instanceof StreamEvent.RunEnd,
                "the turn must still terminate");
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void withoutAGateTheTextIsNotDeferred() {
        ChatClient ok = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                return Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.TextDelta("hello"),
                        new StreamEvent.RunEnd("stop", List.of(new ContentBlock.TextBlock("hello"))));
            }
            @Override public String modelId() { return "m"; }
        };
        AppState state = new AppState("s1", Path.of(""));
        QueryEngine engine = newEngine(state, ok);
        assertEquals(null, engine.responseQualityGate(), "no gate is installed by default");

        List<StreamEvent> events = new ArrayList<>();
        engine.query("hi").forEach(events::add);

        // The default behaviour is unchanged: RunStart, TextDelta, RunEnd.
        assertEquals(3, events.size(), "the default event shape must not change: " + events.size());
        assertTrue(events.get(1) instanceof StreamEvent.TextDelta,
                "the text must still stream as it arrives");
    }

    // ----- helpers -----

    private static String textOf(List<StreamEvent> events) {
        StringBuilder sb = new StringBuilder();
        for (StreamEvent e : events) {
            if (e instanceof StreamEvent.TextDelta t) sb.append(t.text());
            if (e instanceof StreamEvent.SideNote s) sb.append("[").append(s.kind()).append("]");
        }
        return sb.toString();
    }

    private static QueryEngine newEngine(AppState state, ChatClient client) {
        return newEngine(state, client, new AtomicInteger());
    }

    private static QueryEngine newEngine(AppState state, ChatClient client, AtomicInteger toolRuns) {
        org.aethercode.core.engine.PermissionPolicy allowAll =
                (tool, input, ctx) -> CompletableFuture.completedFuture(
                        new org.aethercode.core.permission.PermissionResult.Allow(Map.of()));
        org.aethercode.core.engine.StreamingToolExecutor countingExec =
                new org.aethercode.core.engine.StreamingToolExecutor(allowAll, 1) {
                    @Override
                    public java.util.stream.Stream<Event> run(
                            List<ContentBlock.ToolUseBlock> batch, AppState appState) {
                        List<Event> events = new ArrayList<>();
                        for (ContentBlock.ToolUseBlock tu : batch) {
                            toolRuns.incrementAndGet();
                            events.add(new Event.Started(tu.id(), tu.name(), tu.input()));
                            Message toolMsg = Message.toolResult(tu.id(), "ok", false);
                            appState.appendMessage(toolMsg);
                            events.add(new Event.Completed(tu.id(), "ok", false));
                        }
                        events.add(new Event.BatchEnd());
                        return events.stream();
                    }
                };
        return new QueryEngine(state, client, allowAll, "", null, countingExec, null, null);
    }


}
