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
import org.aethercode.memory.ForgettingPolicy;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.MemoryLifecycle;
import org.aethercode.memory.ProjectMemoryCompressor;
import org.aethercode.memory.SessionMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R473 — the memory store's {@code accessCount}: WHAT it counts.
 *
 * <h2>★ THE DECISION THIS PINS ★</h2>
 * <p>The counter has three candidate meanings — "it was recalled" /
 * "the model adopted it" / "both" — and the field name does not say
 * which one it is. The verdict:
 *
 * <p><b>IT COUNTS SURFACINGS.</b> The item was put in front of the
 * model ⇒ the counter moves. The model may then ignore it entirely.
 *
 * <h2>★ WHY NOT "THE MODEL ADOPTED IT" ★</h2>
 * <p>Nothing in this repository observes adoption. Deciding it would
 * need a model judgement (did the answer use this?) — an LLM call per
 * surfaced memory, an uncertain answer, and a second counter nobody
 * recomputes. The forgetting policy's frequency term wants a cheap,
 * deterministic signal, and "this keeps coming up" is one.
 *
 * <h2>★ WHY NOT "BOTH" ★</h2>
 * <p>Because the second counter would have to be guessed, and a
 * guessed counter is worse than an absent one: a reader would take it
 * for a measurement.
 */
class AetherCodeEngineAccessCountSemanticsR473Test {

    @TempDir Path root;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;
    private MemoryLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        session = new SessionMemoryStore(root.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> Optional.empty();
        store = new LayeredMemoryStore(root.resolve("base"), "test-agent", session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
        MemoryAudit.clearForTesting();
        MemoryAudit audit = MemoryAudit.enable(root.resolve("base"));
        MemoryAudit.setInstanceForTesting(audit);
        lifecycle = new MemoryLifecycle("sess-r473c", "test-agent", store,
                ForgettingPolicy.defaults(), audit, MemoryLifecycle.Config.defaults());
    }

    @AfterEach
    void tearDown() {
        if (lifecycle != null) lifecycle.stop();
        MemoryAudit.clearForTesting();
        if (session != null) session.close();
    }

    /** a client whose answer does NOT contain the memory's content. */
    private static ChatClient answering(String answer, AtomicReference<String> prompt) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                prompt.set(systemPrompt);
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock(answer))));
            }

            @Override public String modelId() { return "m"; }
        };
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theCounterMovesEvenWhenTheModelIgnoresTheMemory() throws Exception {
        var item = store.userStore().add("the user prefers dark mode", "user", List.of());

        AtomicReference<String> prompt = new AtomicReference<>();
        Path cwd = root.resolve("work");
        Files.createDirectories(cwd);
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s1")
                .memoryLifecycle(lifecycle)
                .build();
        // the model answers WITHOUT using the memory
        e.setChatClient(answering("I do not know.", prompt));

        e.query("what does the user prefer").forEach(ev -> { });

        assertThat(prompt.get())
                .as("the memory was surfaced")
                .contains("the user prefers dark mode");
        assertThat(store.userStore().get(item.id()).orElseThrow().accessCount())
                .as("★ the counter counts SURFACINGS, not adoption: the model "
                        + "ignored the memory and the counter still moved")
                .isEqualTo(1);
    }
}
