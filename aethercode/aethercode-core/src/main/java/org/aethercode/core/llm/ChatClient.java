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

import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Backend-agnostic chat client. The {@link org.aethercode.core.engine.QueryEngine} consumes this;
 * the {@code aethercode-llm} module provides the concrete Anthropic implementation, and an
 * OpenAI-compatible one can slot in identically.
 *
 * <p>The {@link #stream(List, String, List)} method is the live wire: it takes the assembled
 * conversation so far, the system prompt, and the active tool pool, and yields a stream of
 * {@link StreamEvent}s. Implementations are expected to be lazy and to surface {@code tool_use}
 * blocks as soon as the API signals them (not buffered to the end of the response).
 */
public interface ChatClient {

    /**
     * Send the messages and stream the response.
     *
     * @param messages     the conversation history (already normalized for the wire)
     * @param systemPrompt the fully assembled system prompt
     * @param tools        the tool pool the model is allowed to call
     */
    Stream<StreamEvent> stream(
            List<Message> messages,
            String systemPrompt,
            List<Tool> tools
    );

    /**
     * The model identifier this client targets — surfaced in {@code RunStart} and used by the
     * compact / context module to budget tokens.
     */
    String modelId();

    /**
     * R420p: ONE-SHOT completion — ask the model one question and take the
     * answer back as text.
     *
     * <p>★ WHY THIS IS A DEFAULT METHOD ★ the wire has exactly ONE shape
     * ({@link #stream(List, String, List)}), so a single-shot call is that
     * shape with one user message, no tools, and the text deltas
     * concatenated. Every existing implementation therefore inherits a real
     * one-shot capability for free — and the two callers that needed it (the
     * memory-side compressor, on both wirings) stop having to fake one.
     *
     * <p>★ WHY IT MIRRORS {@code SessionTitleSummarizer.summarize} ★ that is
     * the repository's existing one-shot shape: collect
     * {@link StreamEvent.TextDelta}, and treat a terminal
     * {@link StreamEvent.RunEnd} whose
     * {@link StreamEvent.RunEnd#isErrorOutcome()} is true as a failure —
     * the engine's OWN classification (R743 / R750d), not a hand-rolled
     * prefix match.
     *
     * <p>★ ★ ONE IMPLEMENTATION ★ ★ the judge's bridge
     * ({@code core.eval.ChatClientJudge}) used to carry its own copy of
     * this bridge; it now DELEGATES here. Two copies of one truth drift,
     * and the copy that drifts is the one nobody reads twice.
     *
     * <p>★ WHAT IT DOES NOT HIDE ★ a transport that throws propagates the
     * throw (the caller decides whether to log it and fall back); an
     * <em>empty</em> answer is the signal for "there is nothing to use
     * here", which is what a caller falls back from.
     *
     * @param prompt the instruction the model sees — it carries its own
     *                instructions, so no system prompt is sent
     * @return the model's text, or empty when there is none: a blank prompt,
     *         a client that produced no text, or a call that ended in an error
     */
    default Optional<String> complete(String prompt) {
        return complete(prompt, null);
    }

    /**
     * {@link #complete(String)} with an explicit system prompt.
     *
     * @param systemPrompt the system prompt, or {@code null} for none
     */
    default Optional<String> complete(String prompt, String systemPrompt) {
        if (prompt == null || prompt.isBlank()) return Optional.empty();
        StringBuilder deltas = new StringBuilder();
        StringBuilder finalBlocks = new StringBuilder();
        boolean[] failed = {false};
        try (Stream<StreamEvent> events =
                     stream(List.of(Message.userText(prompt)), systemPrompt, List.of())) {
            events.forEach(ev -> {
                if (ev instanceof StreamEvent.TextDelta td) {
                    deltas.append(td.text() == null ? "" : td.text());
                } else if (ev instanceof StreamEvent.RunEnd re) {
                    // The transport reports failures as a terminal
                    // event rather than by throwing — ask the
                    // engine's own classifier, not a prefix match.
                    if (re.isErrorOutcome()) failed[0] = true;
                    // ★ SOME PROVIDERS DELIVER THE WHOLE ANSWER IN THE
                    // FINAL BLOCKS AND NO DELTAS AT ALL ★ keep them as a
                    // fallback, or the caller is left with nothing.
                    // (This rule came from the judge bridge, which had
                    // carried its own copy of it — see the R420p note.)
                    for (ContentBlock b : re.finalBlocks()) {
                        if (b instanceof ContentBlock.TextBlock tb) {
                            finalBlocks.append(tb.text() == null ? "" : tb.text());
                        }
                    }
                }
            });
        }
        // ★ A CALL THAT ENDED IN AN ERROR HAS NO ANSWER ★ not even a
        // partial one: handing back half an answer lets a caller
        // measure something that never arrived.
        if (failed[0]) return Optional.empty();
        String text = deltas.toString();
        if (text.isBlank()) text = finalBlocks.toString();
        text = text.trim();
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    /** Common parameters; transport-agnostic. R136.4: the
     *  record now also carries {@code contextWindow} so
     *  downstream callers (engine, compactor) can plan
     *  token budgets without re-querying the provider
     *  spec. Old 4-arg callers get the deprecated
     *  overload; new code should always pass the
     *  context window explicitly. */
    record Options(
            String apiKey,
            String baseUrl,
            int maxTokens,
            int contextWindow,
            double temperature
    ) {
        public static Options defaults() {
            return new Options(System.getenv("ANTHROPIC_API_KEY"),
                    "https://api.anthropic.com", 8000, 200_000, 1.0);
        }
        public Options withApiKey(String k) {
            return new Options(k, baseUrl, maxTokens, contextWindow, temperature);
        }
        public Options withBaseUrl(String u) {
            return new Options(apiKey, u, maxTokens, contextWindow, temperature);
        }
        public Options withMaxTokens(int n) {
            return new Options(apiKey, baseUrl, n, contextWindow, temperature);
        }
        public Options withContextWindow(int n) {
            return new Options(apiKey, baseUrl, maxTokens, n, temperature);
        }
        /** R136.4: deprecated 4-arg overload, kept for
         *  backward compat with callers that don't yet
         *  know the model's context window. Defaults
         *  contextWindow to 200K (the Claude 3 family
         *  baseline). */
        @Deprecated
        public Options(String apiKey, String baseUrl, int maxTokens, double temperature) {
            this(apiKey, baseUrl, maxTokens, 200_000, temperature);
        }
        public Map<String, Object> toMap() {
            return Map.of("api_key", apiKey == null ? "" : "***", "base_url", baseUrl,
                    "max_tokens", maxTokens, "context_window", contextWindow,
                    "temperature", temperature);
        }
    }
}
