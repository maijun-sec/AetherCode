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

package org.aethercode.core.llm;

import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420p — core's {@link ChatClient} grew a single-shot {@code complete(prompt)}.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The memory-side compressor asks for a ONE-SHOT completion — its own
 * functional interface is {@code Optional<String> complete(String prompt)} —
 * but core's {@code ChatClient} only had
 * {@code stream(messages, systemPrompt, tools)}, {@code modelId()} and
 * {@code Options}. Both production wirings therefore gave up before they
 * started, and every branch of both returned {@code Optional.empty()} ⇒
 * the memory-side compression fidelity was <b>permanently 0</b>: not a
 * configuration state, an interface-shape fact.
 *
 * <h2>★ WHY A DEFAULT METHOD ★</h2>
 * <p>The wire has exactly one shape, so a one-shot call is that shape with
 * one user message, no tools, and the text deltas concatenated. Every
 * implementation inherits it — which is what lets the two wirings stop
 * faking one.
 *
 * <h2>★ WHY THE ERROR RUN END MATTERS ★</h2>
 * <p>A transport reports a failure as a terminal {@link StreamEvent.RunEnd},
 * not by throwing. A call that produced half an answer and then failed must
 * NOT hand that half back — and the failure verdict has to come from the
 * engine's own classifier ({@code isErrorOutcome()}), not from a prefix
 * match on the wire string.
 */
class ChatClientCompleteR420pTest {

    /** A client that replays a fixed script and records what it was asked. */
    private static final class ScriptedClient implements ChatClient {
        private final List<StreamEvent> script;
        final List<List<Message>> seenMessages = new ArrayList<>();
        final List<String> seenSystemPrompts = new ArrayList<>();
        final List<Integer> seenToolCounts = new ArrayList<>();

        ScriptedClient(List<StreamEvent> script) {
            this.script = script;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages,
                                          String systemPrompt,
                                          List<Tool> tools) {
            seenMessages.add(List.copyOf(messages));
            seenSystemPrompts.add(systemPrompt);
            seenToolCounts.add(tools == null ? -1 : tools.size());
            return script.stream();
        }

        @Override
        public String modelId() {
            return "scripted";
        }
    }

    private static StreamEvent.TextDelta text(String s) {
        return new StreamEvent.TextDelta(s);
    }

    private static StreamEvent.RunEnd stop() {
        return new StreamEvent.RunEnd("stop", List.of());
    }

    private static StreamEvent.RunEnd error(String reason) {
        return new StreamEvent.RunEnd("error: " + reason, List.of());
    }

    @Test
    void itConcatenatesTheTextDeltas() {
        ScriptedClient c = new ScriptedClient(List.of(text("模型写的"), text("摘要"), stop()));
        assertThat(c.complete("prompt").orElseThrow())
                .as("★ the one-shot answer is the concatenated text")
                .isEqualTo("模型写的摘要");
    }

    @Test
    void aBlankPromptIsNotEvenSent() {
        ScriptedClient c = new ScriptedClient(List.of(text("x"), stop()));
        assertThat(c.complete("   ")).as("★ a blank prompt has no answer").isEmpty();
        assertThat(c.seenMessages).as("★ and it never reached the wire").isEmpty();
    }

    @Test
    void noTextMeansNoAnswer() {
        ScriptedClient c = new ScriptedClient(List.of(stop()));
        assertThat(c.complete("prompt"))
                .as("★ a client that said nothing has nothing to hand back")
                .isEmpty();
    }

    @Test
    void aFailedCallHandsBackNothing() {
        ScriptedClient c = new ScriptedClient(List.of(text("半句"), error("RuntimeException: 500")));
        assertThat(c.complete("prompt"))
                .as("★ a half answer from a failed call must not be used")
                .isEmpty();
    }

    @Test
    void aCleanStopKeepsTheText() {
        ScriptedClient c = new ScriptedClient(List.of(text("答"), stop()));
        assertThat(c.complete("prompt").orElseThrow())
                .as("★ a clean stop is not a failure")
                .isEqualTo("答");
    }

    @Test
    void thePromptIsSentAsOneUserMessageAndNoTools() {
        ScriptedClient c = new ScriptedClient(List.of(text("答"), stop()));
        c.complete("把这条变更日志压成一段");

        assertThat(c.seenMessages).hasSize(1);
        Message m = c.seenMessages.get(0).get(0);
        assertThat(m.role()).isEqualTo(Role.USER);
        assertThat(m.textContent()).isEqualTo("把这条变更日志压成一段");
        assertThat(c.seenToolCounts)
                .as("★ a one-shot call must not offer tools")
                .containsExactly(0);
        assertThat(c.seenSystemPrompts.get(0))
                .as("★ the prompt carries its own instructions")
                .isNull();
    }

    @Test
    void aProviderThatAnswersOnlyInTheFinalBlocksStillCounts() {
        // some providers deliver the whole answer in the final blocks
        // and no deltas at all
        ScriptedClient c = new ScriptedClient(List.of(
                new StreamEvent.RunEnd("stop",
                        List.of(new org.aethercode.core.message.ContentBlock.TextBlock("全在最后")))));
        assertThat(c.complete("prompt").orElseThrow())
                .as("★ 没有 delta 时，终局的 final blocks 就是答案")
                .isEqualTo("全在最后");
    }

    @Test
    void theJudgeBridgeUsesTheSameOneShotImplementation() {
        ScriptedClient c = new ScriptedClient(List.of(text("答"), stop()));
        String viaJudge = new org.aethercode.core.eval.ChatClientJudge(c).complete("prompt", 100);
        assertThat(viaJudge)
                .as("★ 判官桥与单发实现是同一份 —— 不是两份会漂的拷贝")
                .isEqualTo("答");
    }

    @Test
    void anExplicitSystemPromptIsPassedThrough() {
        ScriptedClient c = new ScriptedClient(List.of(text("答"), stop()));
        c.complete("prompt", "只输出标题");

        assertThat(c.seenSystemPrompts.get(0)).isEqualTo("只输出标题");
    }
}
