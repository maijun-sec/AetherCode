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
 * R473 — the session summary is READ BACK.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The daemon's memory extractor writes a digest of a long conversation
 * into the session scope — and until R473 <b>nothing read it</b>. The
 * engine skipped the SESSION scope on the recall path (correctly: that
 * scope's authoritative store is the daemon's SQLite, which holds k/v
 * facts, not a conversation digest), so the daemon paid one model call
 * per threshold crossing and the file was write-only.
 *
 * <p>★ WHY THE TEST SITS AT THE SDK LEVEL ★ the defect was a JOIN: the
 * memory module wrote, the SDK module had to read. Only a test that can
 * see the prompt the model receives can tell whether the digest
 * arrived.
 */
class AetherCodeEngineSessionSummaryR473Test {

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
        lifecycle = new MemoryLifecycle("sess-r473", "test-agent", store,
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
    void theDigestReachesTheModel() throws Exception {
        Path f = store.sessionSummaryFile("s1");
        Files.createDirectories(f.getParent());
        Files.writeString(f, "- the user prefers junit 5\n- the project uses Maven");

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("where is the test runner configured").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ a summary nobody reads is a summary nobody wrote")
                .contains("the user prefers junit 5")
                .contains("the project uses Maven")
                .contains("## Session summary");
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void noSummaryMeansNoSection() throws Exception {
        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("hello").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ no digest, no section -- the prompt must not carry an empty header")
                .doesNotContain("## Session summary");
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void anotherSessionsDigestIsNotInjected() throws Exception {
        // the digest is per session: another session's file must not leak
        // into this one's prompt.
        Path other = store.sessionSummaryFile("s2");
        Files.createDirectories(other.getParent());
        Files.writeString(other, "- a fact from ANOTHER session");

        AtomicReference<String> prompt = new AtomicReference<>();
        AetherCodeEngine e = engine(root.resolve("work"), prompt);

        e.query("hello").forEach(ev -> { });

        assertThat(prompt.get())
                .as("★ the summary belongs to ONE session")
                .doesNotContain("a fact from ANOTHER session");
    }
}
