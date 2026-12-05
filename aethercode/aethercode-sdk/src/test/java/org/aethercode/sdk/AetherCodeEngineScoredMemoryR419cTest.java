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
 * R419c — the set the forgetting policy scores must BE the set the model
 * sees.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>Until R419c the two sets never overlapped. The scored set is the
 * {@code FileBackedMemory} entries in {@code MEMORY.md}; the seen set is the
 * other {@code .md} files under the memory dir — and
 * {@code MemoryRecall.candidates（原 scan）} skips {@code MEMORY.md} BY NAME, while the only
 * class that read it ({@code MemoryPromptBuilder}) had no production caller.
 * So the policy scored a set nobody read and tombstoned a set nobody had
 * seen: a forgetting policy with no subject.
 *
 * <h2>★ WHY THIS TEST IS AT THE SDK LEVEL ★</h2>
 * <p>The half that was broken is the JOIN between two modules: the memory
 * module picks the entries, the SDK module puts them in the system prompt.
 * A memory-module test can only see that the entries were picked; only an
 * SDK-level test can see that they reached the model. The defect was
 * precisely a join defect, so the test has to sit on the join.
 */
class AetherCodeEngineScoredMemoryR419cTest {

    @TempDir Path root;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;
    private MemoryLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        session = new SessionMemoryStore(root.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> java.util.Optional.empty();
        store = new LayeredMemoryStore(root.resolve("base"), "test-agent", session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
        MemoryAudit.clearForTesting();
        MemoryAudit audit = MemoryAudit.enable(root.resolve("base"));
        MemoryAudit.setInstanceForTesting(audit);
        lifecycle = new MemoryLifecycle("sess-r419c", "test-agent", store,
                ForgettingPolicy.defaults(), audit, MemoryLifecycle.Config.defaults());
    }

    @AfterEach
    void tearDown() {
        if (lifecycle != null) lifecycle.stop();
        MemoryAudit.clearForTesting();
        if (session != null) session.close();
    }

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

    private AetherCodeEngine engine(Path cwd, AtomicReference<String> prompt) throws Exception {
        Files.createDirectories(cwd);
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s1")
                .memoryLifecycle(lifecycle)
                .build();
        e.setChatClient(capturing(prompt));
        return e;
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theScoredEntryReachesTheModel() throws Exception {
        var item = store.userStore().add("the user prefers dark mode", "user", List.of());
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("这个仓库里的 XxxUtil 在哪里").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ the entry the forgetting policy scores must reach the model")
                .contains("the user prefers dark mode");
        assertThat(store.userStore().get(item.id()).orElseThrow().accessCount())
                .as("being put in front of the model IS an access")
                .isEqualTo(1);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theSecondTurnDoesNotInflateTheCounter() throws Exception {
        var item = store.userStore().add("the user prefers dark mode", "user", List.of());
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("第一次").forEach(ev -> { });
        e.query("第二次").forEach(ev -> { });

        assertThat(store.userStore().get(item.id()).orElseThrow().accessCount())
                .as("★ the counter must count SURFACINGS, not turns")
                .isEqualTo(1);
        assertThat(prompt.get()).contains("the user prefers dark mode");
    }
}
