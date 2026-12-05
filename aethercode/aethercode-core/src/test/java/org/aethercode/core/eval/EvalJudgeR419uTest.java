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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.app.AppState;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: the JUDGE must live in the repository.
 *
 * <p>★ WHAT WAS BROKEN ★ {@link JudgeClient} and {@link LlmClient}
 * had ZERO production callers. The daemon ran the agent and handed
 * out raw text; a process OUTSIDE the daemon decided whether that
 * text was good. So the protocol that decides "过没过" was not
 * something this codebase could answer, and an {@code llm-judge}
 * request got no verdict at all.
 *
 * <p>★ WHAT THIS PINS ★ with a judge wired in, an
 * {@code llm-judge} request is judged by the daemon and the verdict
 * travels with the result. Without a judge, the old behaviour is
 * kept: NO verdict (not a fabricated one, and not a failed run).
 */
class EvalJudgeR419uTest {

    private static final class ScriptedClient implements ChatClient {
        private final String text;
        private final AtomicReference<String> promptSeen = new AtomicReference<>();

        ScriptedClient(String text) {
            this.text = text;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            promptSeen.set(messages.isEmpty() ? "" : String.valueOf(messages.get(0)));
            return Stream.of(
                    new StreamEvent.RunStart("run-1", "minimax"),
                    new StreamEvent.TextDelta(text),
                    new StreamEvent.RunEnd("end_turn",
                            List.of(new ContentBlock.TextBlock(text))));
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static QueryEngine engineWith(ChatClient client) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "BASE PROMPT", m -> {}, exec, null, null);
    }

    private static EvalRequest llmJudgeRequest() {
        return new EvalRequest("A2.1.1", "A2", "a test", "a description",
                "do the thing", Map.of(), List.of(), Map.of(),
                "llm-judge", List.of(), 1);
    }

    @Test
    void anLlmJudgeRequestIsJudgedWhenTheDaemonHasAJudge() {
        AtomicReference<String> asked = new AtomicReference<>();
        LlmClient judge = (prompt, maxTokens) -> {
            asked.set(prompt);
            return "SCORE: 0.9\nRATIONALE: it answered the question";
        };

        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new ScriptedClient("an answer")))
                .judgeClient(judge)
                .build()
                .run(llmJudgeRequest(), 0, 5.0, 60_000L);

        assertThat(asked.get())
                .as("the judge must actually be asked")
                .isNotNull();
        assertThat(r.score).isEqualTo(0.9);
        assertThat(r.passed).isTrue();
        assertThat(r.metadata).containsEntry("verdict", "llm-judge");
    }

    @Test
    void aLowJudgeScoreIsNotAPass() {
        LlmClient judge = (prompt, maxTokens) -> "SCORE: 0.2\nRATIONALE: wrong";

        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new ScriptedClient("an answer")))
                .judgeClient(judge)
                .build()
                .run(llmJudgeRequest(), 0, 5.0, 60_000L);

        assertThat(r.score).isEqualTo(0.2);
        assertThat(r.passed).isFalse();
    }

    @Test
    void withoutAJudgeThereIsStillNoVerdict() {
        // R419f's rule, kept: a daemon that cannot judge says so
        // rather than inventing a verdict or failing the run.
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new ScriptedClient("an answer")))
                .build()
                .run(llmJudgeRequest(), 0, 5.0, 60_000L);

        assertThat(r.passed).isNull();
        assertThat(r.score).isNull();
        assertThat(r.metadata).doesNotContainKey("verdict");
        assertThat(r.isSuccess()).isTrue();
    }

    @Test
    void theJudgeBridgeSpeaksTheProductionStreamingProtocol() {
        ScriptedClient client = new ScriptedClient("well hello there");

        String text = new ChatClientJudge(client).complete("a prompt", 100);

        assertThat(text).contains("well hello there");
    }
}
