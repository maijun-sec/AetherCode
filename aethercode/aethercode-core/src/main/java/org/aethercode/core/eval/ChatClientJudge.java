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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;

import java.util.List;

/**
 * R419u: the bridge from the production chat client to the eval
 * module's judge interface.
 *
 * <p>★ WHY THIS EXISTS ★ {@link JudgeClient} is the judge protocol
 * and it was written against {@link LlmClient}, a one-shot
 * string-in/string-out interface. Nothing in production implemented
 * it, so the judge had zero production callers and the whole
 * "model as judge" half of the evaluation lived outside the
 * repository, in another process. This adapter is the missing
 * half: it speaks the production streaming protocol and hands the
 * judge one plain string.
 *
 * <p>★ NO TOOLS ★ the judge is given no tools and no tool table.
 * A judge that could act would be a second agent, not a judge.
 */
public final class ChatClientJudge implements LlmClient {

    private final ChatClient client;

    public ChatClientJudge(ChatClient client) {
        this.client = client;
    }

    @Override
    public String complete(String prompt, int maxTokens) {
        if (client == null || prompt == null) return "";
        StringBuilder sb = new StringBuilder();
        StringBuilder fallback = new StringBuilder();
        client.stream(List.of(Message.userText(prompt)), "", List.of())
                .forEach(e -> {
                    if (e instanceof StreamEvent.TextDelta td) {
                        sb.append(td.text() == null ? "" : td.text());
                    } else if (e instanceof StreamEvent.RunEnd re) {
                        // Some providers deliver the whole answer in the
                        // final blocks and no deltas at all. Keep it as
                        // a fallback so the judge is not left with an
                        // empty answer.
                        for (ContentBlock b : re.finalBlocks()) {
                            if (b instanceof ContentBlock.TextBlock tb) {
                                fallback.append(tb.text() == null ? "" : tb.text());
                            }
                        }
                    }
                });
        String text = sb.toString();
        if (text.isBlank()) text = fallback.toString();
        // ★ THE TOKEN CAP IS NOT ENFORCED HERE ★ the chat-client
        // API has no token parameter, and truncating the judge's
        // answer by characters would cut the score line off the
        // end. The provider's own limit applies.
        return text;
    }
}
