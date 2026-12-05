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

package org.aethercode.compact;

import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — the compaction summary must ask for the two slots that are
 * NOT "what happened".
 *
 * <p>The eight sections all describe what happened and what is next.
 * Two kinds of state are neither, and both are lost in a compaction
 * that keeps only those:
 *
 * <ul>
 *   <li><b>Runtime Values</b> — the live values the next turn needs
 *       before it can act (a request id, a page cursor, an offset);</li>
 *   <li><b>Guardrails</b> — what was already tried and must not be
 *       tried again.</li>
 * </ul>
 *
 * <p>The contrastive-feedback work on context compression
 * (arXiv:2510.00615) isolates exactly these two failure classes and
 * gives them fixed slots in the summary template.
 *
 * <p>The test pins the INVARIANT — the prompt asks for both, by
 * name — not the exact wording.
 */
class StructuredCompactor8R419Test {

    /** capture the prompt the compactor sends. */
    private static String promptFor(List<Message> messages) {
        final List<String> captured = new ArrayList<>();
        org.aethercode.core.llm.ChatClient client = new org.aethercode.core.llm.ChatClient() {
            @Override public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> msgs, String systemPrompt,
                    List<org.aethercode.core.tool.Tool> tools) {
                captured.add(msgs.get(0).content().stream()
                        .filter(b -> b instanceof org.aethercode.core.message.ContentBlock.TextBlock)
                        .map(b -> ((org.aethercode.core.message.ContentBlock.TextBlock) b).text())
                        .findFirst().orElse(""));
                return java.util.stream.Stream.of(
                        new StreamEvent.TextDelta("summary"),
                        new StreamEvent.RunEnd("ok", List.of()));
            }
            @Override public String modelId() { return "test-model"; }
        };
        StructuredCompactor8 sc = new StructuredCompactor8(client);
        sc.summarise(messages);
        return captured.isEmpty() ? "" : captured.get(0);
    }

    @Test
    void thePromptAsksForGuardrails() {
        String prompt = promptFor(List.of(Message.userText("hello")));
        assertThat(prompt)
                .as("the summary template must ask for a Guardrails slot")
                .containsIgnoringCase("Guardrails");
    }

    @Test
    void thePromptAsksForRuntimeValues() {
        String prompt = promptFor(List.of(Message.userText("hello")));
        assertThat(prompt)
                .as("the summary template must ask for a Runtime Values slot")
                .containsIgnoringCase("Runtime Values");
    }

    @Test
    void theEightSectionsAreStillTheEightSections() {
        // the two slots are NAMED slots INSIDE the existing eight
        // headings — the section contract (and the class's name) stay
        // true.
        String prompt = promptFor(List.of(Message.userText("hello")));
        for (String heading : List.of("## Goal", "## Progress", "## Active Constraints",
                "## Decisions", "## Files Touched", "## Open Questions",
                "## Current State", "## Next Steps")) {
            assertThat(prompt).contains(heading);
        }
        assertThat(prompt).contains("8 sections");
    }
}
