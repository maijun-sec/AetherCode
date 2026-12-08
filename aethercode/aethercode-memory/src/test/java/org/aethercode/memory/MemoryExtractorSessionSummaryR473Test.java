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

package org.aethercode.memory;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R473 — the session summary the extractor writes: WHAT it writes, and
 * WHERE.
 *
 * <h2>★ THE THREE DEFECTS THIS PINS ★</h2>
 * <ol>
 *   <li><b>The file held the model's prose, not the digest.</b> The old
 *   code handed the subagent a sandboxed {@code file_edit} and then ran
 *   {@code Files.writeString(memoryFile, summary)} with the text the
 *   model had emitted — so the digest the subagent had written was
 *   overwritten by whatever the model said last ("done"). The file was
 *   never a summary. Now the model returns the digest and the parent
 *   writes it.</li>
 *   <li><b>The file had no session identity.</b> It lived in
 *   {@code agent-session-memory/<agentType>}, so every session wrote to
 *   the same path and each one overwrote the last.</li>
 *   <li><b>The name collided with a different convention.</b>
 *   {@code MEMORY.md} is the agent-maintained INDEX of a memory
 *   directory, and the recall path skips it by name on purpose — so a
 *   summary parked under that name could never be recalled by the file
 *   walker either.</li>
 * </ol>
 */
class MemoryExtractorSessionSummaryR473Test {

    @TempDir Path tmp;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;

    @BeforeEach
    void setUp() {
        session = new SessionMemoryStore(tmp.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> Optional.empty();
        store = new LayeredMemoryStore(tmp.resolve("base"), "test-agent", session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
    }

    @AfterEach
    void tearDown() {
        if (session != null) session.close();
    }

    /** a chat client that answers with a fixed text. */
    private static ChatClient answering(String text) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", "stub"),
                        new StreamEvent.TextDelta(text),
                        new StreamEvent.RunEnd("end_turn", List.of()));
            }

            @Override
            public String modelId() { return "stub"; }
        };
    }

    private static List<Message> transcript() {
        return List.of(
                Message.userText("we use junit 5"),
                Message.assistantText("noted, junit 5 it is"));
    }

    @Test
    void theFileHoldsTheDigestAndNotTheModelsProse() throws Exception {
        MemoryExtractor ex = new MemoryExtractor(
                answering("- the user prefers junit 5"), store::sessionSummaryFile);

        boolean wrote = ex.extract(transcript(), "sess-a");

        assertThat(wrote).isTrue();
        String body = Files.readString(ex.memoryFile("sess-a"));
        assertThat(body)
                .as("★ the file must hold the digest")
                .contains("the user prefers junit 5");
    }

    @Test
    void twoSessionsDoNotShareOneFile() throws Exception {
        MemoryExtractor ex = new MemoryExtractor(
                answering("- session A digest"), store::sessionSummaryFile);

        ex.extract(transcript(), "sess-a");
        ex.extract(transcript(), "sess-b");

        assertThat(ex.memoryFile("sess-a"))
                .as("★ each session needs its own file")
                .isNotEqualTo(ex.memoryFile("sess-b"));
        assertThat(Files.readString(ex.memoryFile("sess-a"))).contains("session A digest");
        assertThat(Files.readString(ex.memoryFile("sess-b"))).contains("session A digest");
    }

    @Test
    void theSummaryIsNotTheMemoryEntrypoint() {
        MemoryExtractor ex = new MemoryExtractor(answering("x"), store::sessionSummaryFile);

        assertThat(ex.memoryFile("sess-a").getFileName().toString())
                .as("★ MEMORY.md is the INDEX convention; a summary must not squat on it")
                .isNotEqualTo(MemoryPaths.ENTRYPOINT_NAME)
                .isEqualTo(MemoryPaths.SESSION_SUMMARY_FILENAME);
    }

    @Test
    void theWriterAndTheReaderResolveTheSameFile() {
        // the writer (the daemon's extractor) and the reader (the
        // engine's prompt assembly) must resolve the SAME path, or the
        // summary is written where nobody looks.
        MemoryLifecycle lifecycle = new MemoryLifecycle("sess-x", "test-agent", store,
                ForgettingPolicy.defaults(), null, MemoryLifecycle.Config.defaults());

        assertThat(lifecycle.sessionSummaryFile("sess-1"))
                .as("★ one derivation of the path: the store owns it")
                .isEqualTo(store.sessionSummaryFile("sess-1"));

        MemoryExtractor ex = new MemoryExtractor(answering("x"), store::sessionSummaryFile);
        assertThat(ex.memoryFile("sess-1")).isEqualTo(store.sessionSummaryFile("sess-1"));
    }

    @Test
    void aSessionIdWithAwkwardCharactersStaysInsideOneSegment() {
        String seg = MemoryPaths.safeSegment("../../etc/passwd");
        assertThat(seg)
                .as("★ a session id must never escape its directory")
                .doesNotContain("/")
                .doesNotContain("\\")
                .doesNotContain(".");

        Path base = tmp.resolve("base");
        assertThat(base.resolve(seg).normalize().getParent())
                .as("★ the resolved path must still sit inside its base")
                .isEqualTo(base);

        assertThat(MemoryPaths.safeSegment(null)).isEqualTo("unknown");
        assertThat(MemoryPaths.safeSegment("  ")).isEqualTo("unknown");
    }
}
