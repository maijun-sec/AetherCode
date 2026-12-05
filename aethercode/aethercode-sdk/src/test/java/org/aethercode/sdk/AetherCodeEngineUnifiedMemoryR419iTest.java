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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419i (B3): the model must see ONE memory list, not two.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The engine injected two memory sections, ordered by two different
 * rules: the topic files by a lexical score with a linear mtime decay,
 * and the structured entries by the forgetting policy's composite. The
 * files had no stored importance; the entries had no relevance to the
 * query at all.
 *
 * <p>Now both kinds are candidates in ONE pool, ranked by ONE
 * three-factor rule (relevance, recency, importance), and rendered as
 * ONE section in ONE order.
 *
 * <h2>★ WHY THIS TEST IS AT THE SDK LEVEL ★</h2>
 * <p>The broken half is the JOIN: the memory module produces candidates,
 * the SDK module decides what reaches the model. Only an SDK-level test
 * can see that a file and an entry ended up in the same list.
 */
class AetherCodeEngineUnifiedMemoryR419iTest {

    /** the engine uses the model id as the agent type — the store must agree. */
    private static final String MODEL = "r419i-model";

    @TempDir Path root;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;
    private MemoryLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        session = new SessionMemoryStore(root.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> java.util.Optional.empty();
        store = new LayeredMemoryStore(root.resolve("base"), MODEL, session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
        MemoryAudit.clearForTesting();
        MemoryAudit audit = MemoryAudit.enable(root.resolve("base"));
        MemoryAudit.setInstanceForTesting(audit);
        lifecycle = new MemoryLifecycle("sess-r419i", MODEL, store,
                ForgettingPolicy.defaults(), audit, MemoryLifecycle.Config.defaults());
    }

    @AfterEach
    void tearDown() {
        if (lifecycle != null) lifecycle.stop();
        MemoryAudit.clearForTesting();
        if (session != null) session.close();
    }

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
    void aFileAndAnEntryEndUpInOneListInOneOrder() throws Exception {
        Path cwd = root.resolve("work");
        Files.createDirectories(cwd);
        // the project-scope memory directory, keyed by the agent type
        Path memDir = cwd.resolve(".aethercode").resolve("agent-memory").resolve(MODEL);
        Files.createDirectories(memDir);
        Files.writeString(memDir.resolve("prefs.md"),
                "importance: 0.9\n# 偏好\n\n用户偏好深色主题\n");
        // the structured entry, in the SAME scope
        store.publicProjectStore(cwd.toString())
                .add("this project is built with gradle", "project", List.of());
        lifecycle.setProjectCwd(cwd.toString());

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s1")
                .model(MODEL)
                .memoryLifecycle(lifecycle)
                .build();
        e.setChatClient(capturing(prompt));

        e.query("用户喜欢什么主题").forEach(ev -> { });

        String p = prompt.get();
        assertThat(p)
                .as("★ both kinds of memory must reach the model")
                .contains("用户偏好深色主题")
                .contains("this project is built with gradle");
        assertThat(p.indexOf("用户偏好深色主题"))
                .as("★ the relevant file must come first — ONE order, not two lists")
                .isLessThan(p.indexOf("this project is built with gradle"));
        assertThat(p.split("# Relevant memories \\(auto-recalled\\)", -1).length - 1)
                .as("★ there must be ONE memory section, not two")
                .isEqualTo(1);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theFileCarriesItsImportanceIntoTheRanking() throws Exception {
        Path cwd = root.resolve("work2");
        Files.createDirectories(cwd);
        Path memDir = cwd.resolve(".aethercode").resolve("agent-memory").resolve(MODEL);
        Files.createDirectories(memDir);
        // the SAME text, but only one file says how important it is
        Files.writeString(memDir.resolve("scored.md"),
                "importance: 0.9\n# note\n\nthe build uses gradle\n");
        Files.writeString(memDir.resolve("unscored.md"),
                "# note\n\nthe build uses gradle\n");

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s2")
                .model(MODEL)
                .memoryLifecycle(lifecycle)
                .build();
        e.setChatClient(capturing(prompt));

        e.query("the build uses gradle").forEach(ev -> { });

        String p = prompt.get();
        assertThat(p).contains("scored.md");
        assertThat(p).contains("unscored.md");
        assertThat(p.indexOf("scored.md"))
                .as("★ the file that records its importance must win the tie")
                .isLessThan(p.indexOf("unscored.md"));
    }
}
