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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419o (B5): the retrieval bandit is ARMED in the production recall
 * path.
 *
 * <p>★ WHY THIS TEST SITS AT THE SDK LEVEL ★ the defect was a JOIN
 * defect: {@code RetrievalBandit} implemented the AEL loop exactly and
 * had ZERO production construction sites — the class could pick an arm,
 * but nothing in the recall path ever asked it which arm to use. A
 * memory-module test can only see that the bandit works; only an
 * SDK-level test can see that the ENGINE consults it.
 */
class AetherCodeEngineRetrievalBanditR419oTest {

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
        lifecycle = new MemoryLifecycle("sess-r419o", "test-agent", store,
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
    void theBanditRunsInTheProductionRecallPath() throws Exception {
        store.userStore().add("the user prefers dark mode in the editor", "user", List.of());
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("dark mode").forEach(ev -> { });

        assertThat(e.retrievalBandit()).as("the engine must have a bandit").isNotNull();
        assertThat(e.retrievalBandit().episodesRecorded())
                .as("★ the recall path must actually consult the bandit")
                .isGreaterThanOrEqualTo(1);
        assertThat(prompt.get()).contains("dark mode");
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aQueryThatMatchesNothingDoesNotOpenAnEpisode() throws Exception {
        store.userStore().add("the user prefers dark mode in the editor", "user", List.of());
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("quantum chromodynamics").forEach(ev -> { });

        assertThat(e.retrievalBandit().episodesRecorded())
                .as("★ a signal-free episode must not teach the bandit anything")
                .isZero();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theBanditCanBeSwitchedOff() throws Exception {
        store.userStore().add("the user prefers dark mode in the editor", "user", List.of());
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);
        e.setRetrievalBandit(null);

        e.query("dark mode").forEach(ev -> { });

        assertThat(e.retrievalBandit()).isNull();
        assertThat(prompt.get())
                .as("the memory must still reach the model without the bandit")
                .contains("dark mode");
    }
}
