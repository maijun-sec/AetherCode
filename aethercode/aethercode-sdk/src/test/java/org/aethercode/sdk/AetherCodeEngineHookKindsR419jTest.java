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

package org.aethercode.sdk;

import org.aethercode.core.app.AppState;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.hooks.Hook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419j (A10) — the ENGINE-SIDE hook kinds must actually fire.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@link Hook.Kind#USER_PROMPT_SUBMIT}, {@link Hook.Kind#STOP} and
 * {@link Hook.Kind#SESSION_IDLE} were declared and <b>never
 * dispatched</b>. The enum's own javadoc claimed the engine fired
 * {@code SESSION_IDLE} "after every StreamEvent.RunEnd"; the engine
 * DID have a session-idle event ({@code AppState.fireSessionIdle})
 * but it never reached the hook registry — so a hook of that kind
 * received nothing at all.
 *
 * <p>★ R502 (H2): NOT "registered in settings.json" ★ the earlier wording
 * here said a hook of that kind "registered in {@code settings.json}
 * received nothing". The hooks block of {@code settings.json} registers
 * four kinds only ({@code PreToolUse} / {@code PostToolUse} /
 * {@code UserPromptSubmit} / {@code Stop}) — {@code SESSION_IDLE} is not
 * one of them, so a session-idle hook has to be registered
 * programmatically. The sentence named a configuration path that does
 * not exist.
 *
 * <p>All three are silent failures: no error, no log line, no event.
 * The only symptom the user sees is a hook that "does nothing".
 */
class AetherCodeEngineHookKindsR419jTest {

    @TempDir Path root;

    private AetherCodeEngine engine(AtomicBoolean modelCalled) throws Exception {
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(root)
                .sessionId("r419j-s1")
                .apiKey("test-key-not-a-real-one")
                .build();
        e.setChatClient(new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                               List<Tool> tools) {
                if (modelCalled != null) modelCalled.set(true);
                return Stream.of(
                        new StreamEvent.RunStart("r1", "m-1"),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m-1"; }
        });
        return e;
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
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void userPromptSubmitIsFiredWhenTheUserPrompts() throws Exception {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        AetherCodeEngine e = engine(null);
        e.hookRegistry().register(recording(Hook.Kind.USER_PROMPT_SUBMIT, seen));

        e.query("do the thing").toList();

        assertThat(seen.get()).as("USER_PROMPT_SUBMIT must be dispatched").isNotNull();
        assertThat(seen.get().toolInput())
                .as("the hook must see the prompt it is gating")
                .containsEntry("prompt", "do the thing");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aBlockedPromptNeverReachesTheModel() throws Exception {
        AtomicBoolean modelCalled = new AtomicBoolean(false);
        AetherCodeEngine e = engine(modelCalled);
        e.hookRegistry().register(new Hook() {
            @Override public Kind kind() { return Kind.USER_PROMPT_SUBMIT; }
            @Override public CompletableFuture<Outcome> run(HookContext ctx) {
                return CompletableFuture.completedFuture(
                        new Outcome.Block("no shell from this project"));
            }
        });

        List<StreamEvent> out = e.query("rm -rf /").toList();

        assertThat(modelCalled.get())
                .as("a refused prompt must NOT reach the model")
                .isFalse();
        assertThat(out).isNotEmpty();
        StreamEvent.RunEnd end = (StreamEvent.RunEnd) out.get(out.size() - 1);
        assertThat(end.stopReason())
                .contains("hook_blocked")
                .contains("no shell from this project");
        assertThat(end.isErrorOutcome())
                .as("the user's request was refused — the run did not do the work")
                .isTrue();
        assertThat(end.isDeterministicHardStop())
                .as("the refusal was deliberate — the engine must not auto-resume")
                .isTrue();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void stopIsFiredWhenTheRunEnds() throws Exception {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        AetherCodeEngine e = engine(null);
        e.hookRegistry().register(recording(Hook.Kind.STOP, seen));

        e.query("do the thing").toList();

        assertThat(seen.get()).as("STOP must be dispatched").isNotNull();
        assertThat(seen.get().sessionId()).isEqualTo("r419j-s1");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void sessionIdleIsFiredWhenTheSessionGoesIdle() throws Exception {
        AtomicReference<Hook.HookContext> seen = new AtomicReference<>();
        AetherCodeEngine e = engine(null);
        e.hookRegistry().register(recording(Hook.Kind.SESSION_IDLE, seen));

        // the engine's own idle event — the protocol layer fires it
        // after the run's stream has drained.
        e.appState().fireSessionIdle(
                new AppState.SessionIdleEvent("run-9", "end_turn", List.of()));

        assertThat(seen.get()).as("SESSION_IDLE must be dispatched").isNotNull();
        assertThat(seen.get().stopReason()).isEqualTo("end_turn");
        assertThat(seen.get().sessionId()).isEqualTo("r419j-s1");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void theModelSideKindsFireThroughTheEngineToo() throws Exception {
        // the two model-side kinds are dispatched by the ChatClient
        // wrapper the engine installs — a subagent's model call goes
        // through the same wrapper, so the kinds fire there too.
        AtomicReference<Hook.HookContext> pre = new AtomicReference<>();
        AtomicReference<Hook.HookContext> post = new AtomicReference<>();
        AetherCodeEngine e = engine(null);
        e.hookRegistry().register(recording(Hook.Kind.PRE_MODEL_QUERY, pre));
        e.hookRegistry().register(recording(Hook.Kind.POST_STREAM_END, post));

        e.query("do the thing").toList();

        assertThat(pre.get()).as("PRE_MODEL_QUERY must be dispatched").isNotNull();
        assertThat(post.get()).as("POST_STREAM_END must be dispatched").isNotNull();
        assertThat(pre.get().modelId()).isEqualTo("m-1");
    }
}
