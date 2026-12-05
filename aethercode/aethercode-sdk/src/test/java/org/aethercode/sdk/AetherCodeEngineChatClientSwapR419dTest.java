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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419d — a model swap must reach the tool executor.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@code AetherCodeEngine.setChatClient} swapped the engine's chat client
 * and pushed it to the {@code QueryEngine} — but NOT to the
 * {@code StreamingToolExecutor}. The executor registers its client ONCE, in
 * the constructor, and hands it to tools through the {@code "chat_client"}
 * CallContext extra.
 *
 * <p>So after a swap:
 * <ul>
 *   <li>the parent turn ran on the NEW client and priced its usage with
 *       {@code effectiveChatClient.modelId()} — the new model;</li>
 *   <li>the SINGLE-SHOT subagent ran on the OLD client (it reads the extra),
 *       and its usage was priced by {@code recordSubagentUsage} with the
 *       engine-level client — also the new model.</li>
 * </ul>
 *
 * <p>⇒ the dashboard priced the old model's work at the new model's rate.
 * The two prices disagreed, and neither of them described the model that
 * actually did the work.
 *
 * <h2>★ WHY A SOURCE PIN IS NOT ENOUGH ★</h2>
 * <p>The fix is one line, but a one-line fix is exactly the kind that
 * regresses silently: the executor is a private field of the engine, so
 * nothing else in the tree fails when it is dropped again. This test reads
 * the executor's client through the public accessor and asserts it is the
 * CURRENT one — so dropping the push turns it red.
 */
class AetherCodeEngineChatClientSwapR419dTest {

    @TempDir Path root;

    /** a ChatClient that only knows its own name. */
    private static ChatClient named(String modelId) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", modelId),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return modelId; }
        };
    }

    private AetherCodeEngine engine() throws Exception {
        return new AetherCodeEngine.Builder()
                .cwd(root)
                .sessionId("r419d-s1")
                .apiKey("test-key-not-a-real-one")
                .build();
    }

    /**
     * R419j (A10): the executor now holds the HOOK-WRAPPED client — the
     * wrapper is what makes {@code PRE_MODEL_QUERY} /
     * {@code POST_STREAM_END} fire on subagent calls too. The
     * assertion below is about the client the executor ultimately
     * reaches, so unwrap it.
     */
    private static ChatClient raw(ChatClient c) {
        if (c instanceof org.aethercode.hooks.HookedChatClient h) return h.delegate();
        return c;
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theExecutorStartsWithTheBootClient() throws Exception {
        AetherCodeEngine e = engine();
        assertThat(e.chatClientOnExecutor())
                .as("the executor must have a client at boot — it hands it to spawn_agent")
                .isNotNull();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aModelSwapReachesTheExecutor() throws Exception {
        AetherCodeEngine e = engine();
        ChatClient before = e.chatClientOnExecutor();
        ChatClient after = named("model-after-swap");

        e.setChatClient(after);

        assertThat(raw(e.chatClientOnExecutor()))
                .as("after setChatClient the executor must hand tools the NEW client — "
                        + "the single-shot subagent reads it from the CallContext extra")
                .isSameAs(after);
        assertThat(raw(e.chatClientOnExecutor()))
                .as("the executor must not keep the boot client after a swap")
                .isNotSameAs(raw(before));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aNullSwapKeepsTheCurrentClient() throws Exception {
        AetherCodeEngine e = engine();
        ChatClient after = named("model-after-swap");
        e.setChatClient(after);

        // setChatClient(null) means "keep what you have" (the setter's own
        // contract). The executor must not be blanked by it.
        e.setChatClient(null);

        assertThat(raw(e.chatClientOnExecutor()))
                .as("setChatClient(null) must not clear the executor's client")
                .isSameAs(after);
    }
}
