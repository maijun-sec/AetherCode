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

package org.aethercode.protocol.methods;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: the judge has to be reachable from the daemon, over the wire.
 *
 * <p>★ WHY THIS GATE EXISTS ★ the judge protocol used to live in a
 * process outside the daemon. The daemon ran the agent and handed
 * out raw text; something else decided whether the text was good.
 * "谁说了算" was not a question this codebase could answer, and an
 * AetherCode user got an evaluation RUNNER rather than an evaluation
 * SYSTEM.
 *
 * <p>The gate is on the ANSWER, not on the spelling: a method that
 * is registered but unreachable would still contain the name.
 */
class AetherCodeMethodsEvalJudgeR419uTest {

    /** A model that always answers with a score. */
    private static final class ScoringClient implements ChatClient {
        private final String answer;

        ScoringClient(String answer) {
            this.answer = answer;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            return Stream.of(
                    new StreamEvent.RunStart("run-1", "minimax"),
                    new StreamEvent.TextDelta(answer),
                    new StreamEvent.RunEnd("end_turn",
                            List.of(new ContentBlock.TextBlock(answer))));
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static AetherCodeEngine engine(Path cwd, String answer) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        engine.setChatClient(new ScoringClient(answer));
        return engine;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    private static Map<String, Object> request() {
        return Map.of(
                "id", "A2.1.1",
                "category", "A2",
                "name", "a test",
                "description", "answer the question",
                "input", Map.of("user_message", "what is 2+2?"),
                "scoring_method", "llm-judge");
    }

    @Test
    void evalJudgeReturnsAScore(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "SCORE: 0.85\nRATIONALE: correct"), n -> { });

        Map<String, Object> resp = asMap(methods.evalJudge(Map.of(
                "request", request(),
                "output", "4")));

        assertThat(resp.get("ok")).isEqualTo(true);
        assertThat(((Number) resp.get("score")).doubleValue()).isEqualTo(0.85);
        assertThat(resp.get("passed")).isEqualTo(Boolean.TRUE);
        assertThat(resp.get("rationale").toString()).contains("correct");
        assertThat(((Number) resp.get("threshold")).doubleValue()).isEqualTo(0.75);
    }

    @Test
    void aLowScoreIsNotAPass(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "SCORE: 0.1\nRATIONALE: wrong"), n -> { });

        Map<String, Object> resp = asMap(methods.evalJudge(Map.of(
                "request", request(),
                "output", "banana")));

        assertThat(((Number) resp.get("score")).doubleValue()).isEqualTo(0.1);
        assertThat(resp.get("passed")).isEqualTo(Boolean.FALSE);
    }

    @Test
    void aMissingRequestIsRefusedLoudly(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "SCORE: 1.0"), n -> { });

        Map<String, Object> resp = asMap(methods.evalJudge(Map.of("output", "x")));

        assertThat(resp.get("ok")).isEqualTo(false);
        assertThat(resp.get("error").toString()).contains("request");
    }
}
