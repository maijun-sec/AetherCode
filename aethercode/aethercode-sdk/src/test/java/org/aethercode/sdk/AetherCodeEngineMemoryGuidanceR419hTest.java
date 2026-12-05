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

package org.aethercode.sdk;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.memory.MemoryPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419h — the agent must be told it HAS a memory, and how to maintain it.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@code MemoryPromptBuilder} had ZERO production callers. The engine
 * injected the RECALLED files, but never told the agent that it has a
 * file-based memory nor how to maintain it. The topic files the recall
 * looks for are written BY THE AGENT — with no instructions, nothing ever
 * wrote them, so the whole {@code .md} recall path had nothing to recall.
 *
 * <h2>★ WHY THIS TEST IS AT THE SDK LEVEL ★</h2>
 * <p>Same reason as the R419c test: the broken half is the JOIN. The
 * memory module can build the guidance; only the SDK module can put it in
 * the system prompt the model actually receives.
 */
class AetherCodeEngineMemoryGuidanceR419hTest {

    @TempDir Path root;

    /** capture the system prompt the model actually receives. */
    private static ChatClient capturing(AtomicReference<String> prompt) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                prompt.set(systemPrompt);
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m"; }
        };
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theMemoryGuidanceAndTheIndexReachTheModel() throws Exception {
        Path cwd = root.resolve("work");
        Files.createDirectories(cwd);
        // the project-scope memory directory, keyed by the agent type
        // (the engine uses the model id as the agent type)
        Path memDir = cwd.resolve(".aethercode").resolve("agent-memory").resolve("r419h-model");
        Files.createDirectories(memDir);
        Files.writeString(MemoryPaths.entrypoint(memDir),
                "# Memory index\n\n- `prefs.md` — how the user likes things\n");

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s1")
                .model("r419h-model")
                .build();
        e.setChatClient(capturing(prompt));

        e.query("这个仓库里的 XxxUtil 在哪里").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ the agent must be told it has a file-based memory")
                .contains("Persistent Agent Memory");
        assertThat(prompt.get())
                .as("★ and the live index must be in front of the model")
                .contains("prefs.md");
        assertThat(prompt.get())
                .contains(memDir.toString());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aMissingMemoryDirectoryMeansNoGuidance() throws Exception {
        // ★ an absent scope gets NO block: telling the agent about a
        // directory it does not have is an instruction it cannot follow.
        Path cwd = root.resolve("work2");
        Files.createDirectories(cwd);

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s2")
                .model("r419h-absent-model")
                .build();
        e.setChatClient(capturing(prompt));

        e.query("你好").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ no memory directory ⇒ no memory guidance")
                .doesNotContain("Persistent Agent Memory");
    }
}
