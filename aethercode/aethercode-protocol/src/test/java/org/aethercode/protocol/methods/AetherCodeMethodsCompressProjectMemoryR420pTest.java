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

package org.aethercode.protocol.methods;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.ProjectMemoryCompressor;
import org.aethercode.memory.ProjectMemoryStore;
import org.aethercode.memory.SessionMemoryStore;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420p — the memory-side compression now really reaches the model.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@code compressProjectMemory} builds its own
 * {@link ProjectMemoryCompressor} with the client from
 * {@code AetherCodeMethods.compressorChatClient()}. That lambda used to
 * return {@code Optional.empty()} on <b>every</b> branch — resolver null,
 * chat null, the normal branch, the catch branch — because core's
 * {@link ChatClient} had no single-shot {@code complete(prompt)} for it to
 * call. So the summary line was always the tag-only
 * {@code "[compressed: N entries]"} one: the memory side compressed
 * nothing, and reported nothing about it.
 *
 * <p>R420p gives core's {@code ChatClient} a single-shot
 * {@code complete(prompt)} and wires the lambda to it ⇒ the model's own
 * words land in the change log.
 *
 * <h2>★ WHY THE FALLBACK IS STILL PINNED ★</h2>
 * <p>The negative path is deliberate, not an accident: no resolver, no
 * client, a failing call — all of them fall back to the tag-only line.
 * A gate that only proves "the model is asked" would happily pass with the
 * fallback broken too; this test pins both ends.
 */
class AetherCodeMethodsCompressProjectMemoryR420pTest {

    private static final String AGENT = "r420p-agent";
    private static final String MODEL_SUMMARY = "模型写的摘要";

    @TempDir Path tmp;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;
    private AetherCodeMethods methods;
    private Path cwd;
    private Path projectMemoryFile;

    /** A client that answers with a fixed sentence. */
    private static final class AnsweringClient implements ChatClient {
        private final AtomicInteger calls;

        AnsweringClient(AtomicInteger calls) {
            this.calls = calls;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages,
                                          String systemPrompt,
                                          List<Tool> tools) {
            calls.incrementAndGet();
            return Stream.of(new StreamEvent.TextDelta(MODEL_SUMMARY),
                    new StreamEvent.RunEnd("stop", List.of()));
        }

        @Override
        public String modelId() {
            return "scripted";
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        cwd = tmp.resolve("proj");
        Path agentDir = cwd.resolve(".aethercode").resolve("agent-memory").resolve(AGENT);
        Files.createDirectories(agentDir);
        projectMemoryFile = agentDir.resolve(ProjectMemoryStore.FILENAME);

        Files.writeString(projectMemoryFile, """
                <!-- PROJECT-INFO:START -->
                # this project uses Java 21
                <!-- PROJECT-INFO:END -->

                <!-- SESSION-CHANGES:START -->
                [s1 2026-12-01T10:00:00Z] change one
                [s2 2026-12-02T10:00:00Z] change two
                [s3 2026-12-03T10:00:00Z] change three
                [s4 2026-12-04T10:00:00Z] change four
                [s5 2026-12-05T10:00:00Z] change five
                [s6 2026-12-06T10:00:00Z] change six
                <!-- SESSION-CHANGES:END -->
                """);

        session = new SessionMemoryStore(tmp.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> java.util.Optional.empty();
        store = new LayeredMemoryStore(tmp.resolve("base"), AGENT, session,
                new ProjectMemoryCompressor(noop), 50, 10, true);

        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .sessionId("s1")
                .model(AGENT)
                .build();
        methods = new AetherCodeMethods(engine, n -> { });
        methods.setMemoryStore(store);
    }

    @AfterEach
    void tearDown() {
        if (session != null) session.close();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(Map<String, Object> params) {
        Object o = methods.compressProjectMemory(params);
        assertThat(o).isInstanceOf(Map.class);
        return (Map<String, Object>) o;
    }

    @Test
    void theModelSummaryReachesTheChangeLog() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        methods.setChatClientResolver(providerModel -> new AnsweringClient(calls));

        Map<String, Object> r = call(Map.of(
                "cwd", cwd.toString(),
                "force", true,
                "keepRecent", 2));

        assertThat(r.get("compressed")).as("★ the change log is compressed").isEqualTo(true);
        assertThat(calls.get()).as("★ the model was actually asked — once").isEqualTo(1);

        String after = Files.readString(projectMemoryFile);
        assertThat(after)
                .as("★ the summary is the model's own text")
                .contains(MODEL_SUMMARY)
                .as("★ and NOT the tag-only line")
                .doesNotContain("[compressed:");
    }

    @Test
    void withoutAWiredClientItFallsBackToTheTagOnlyLine() throws Exception {
        // no resolver installed at all — the deliberate negative path
        Map<String, Object> r = call(Map.of(
                "cwd", cwd.toString(),
                "force", true,
                "keepRecent", 2));

        assertThat(r.get("compressed")).isEqualTo(true);
        assertThat(Files.readString(projectMemoryFile))
                .as("★ no client ⇒ the tag-only fallback, and it must stay")
                .contains("[compressed:");
    }
}
