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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419h — the "compress the project memory" RPC pointed at the wrong file.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>{@code compressProjectMemory} computed its target as
 * {@code MemoryPaths.entrypoint(projectDir)} — that is
 * {@code MEMORY.md}, the AGENT'S MARKDOWN INDEX. But the thing it
 * compresses is the PROJECT CHANGE LOG, which lives in
 * {@code PROJECT_MEMORY.md}'s {@code SESSION-CHANGES} block.
 *
 * <p>So the RPC was pointed at a file that holds no change log at all:
 * every call was a silent no-op. And it was not merely useless — a
 * markdown LINK line starts with {@code [}, which is exactly what the
 * compressor counts as a change-log entry, so an agent index with links
 * could push the entry count over the threshold and make the pass
 * REBUILD the agent's index. The RPC was one call away from destroying
 * the file it was never supposed to touch.
 *
 * <h2>★ WHY NOT JUST CHANGE THE PATH ★</h2>
 * <p>Because {@code ProjectMemoryCompressor.maybeCompress} rewrites the
 * WHOLE file, and {@code PROJECT_MEMORY.md} also carries the
 * project-info block — a direct call would have replaced the project's
 * own description with a change-log summary. The store's own scoped
 * compressor is the only one that can touch this file.
 */
class AetherCodeMethodsCompressProjectMemoryR419hTest {

    private static final String AGENT = "r419h-agent";

    @TempDir Path tmp;

    private SessionMemoryStore session;
    private LayeredMemoryStore store;
    private AetherCodeMethods methods;
    private Path cwd;
    private Path agentDir;
    private Path projectMemoryFile;
    private Path agentIndexFile;

    @BeforeEach
    void setUp() throws Exception {
        cwd = tmp.resolve("proj");
        agentDir = cwd.resolve(".aethercode").resolve("agent-memory").resolve(AGENT);
        Files.createDirectories(agentDir);
        projectMemoryFile = agentDir.resolve(ProjectMemoryStore.FILENAME);
        agentIndexFile = agentDir.resolve("MEMORY.md");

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

        // the agent's index — with a LINK line, because a line starting
        // with "[" is exactly what the old compressor counted as a
        // change-log entry.
        Files.writeString(agentIndexFile, """
                # Memory index

                [link](https://example.invalid) — a reference the agent keeps
                - `prefs.md` — how the user likes things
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
    void itCompressesTheProjectChangeLog() {
        Map<String, Object> r = call(Map.of(
                "cwd", cwd.toString(),
                "force", true,
                "keepRecent", 2));

        assertThat(r.get("compressed")).as("★ the change log must actually be compressed")
                .isEqualTo(true);
        assertThat((Integer) r.get("beforeCount")).isEqualTo(6);
        assertThat((Integer) r.get("afterCount")).isEqualTo(3); // 1 summary + 2 recent
        assertThat((String) r.get("file")).as("★ the target is the PROJECT change log")
                .endsWith(ProjectMemoryStore.FILENAME);
    }

    @Test
    void theProjectInfoBlockSurvivesTheCompression() throws Exception {
        call(Map.of("cwd", cwd.toString(), "force", true, "keepRecent", 2));

        String after = Files.readString(projectMemoryFile);
        assertThat(after)
                .as("★ the project's own description must not be replaced by a summary")
                .contains("# this project uses Java 21")
                .contains(ProjectMemoryStore.PROJECT_INFO_START)
                .contains(ProjectMemoryStore.PROJECT_INFO_END)
                .contains(ProjectMemoryStore.SESSION_CHANGES_END);
        assertThat(after).contains("[compressed:");
    }

    @Test
    void theAgentsIndexIsNotTouched() throws Exception {
        String before = Files.readString(agentIndexFile);

        call(Map.of("cwd", cwd.toString(), "force", true, "keepRecent", 2));

        assertThat(Files.readString(agentIndexFile))
                .as("★ the agent's index is not the file this RPC compresses")
                .isEqualTo(before);
    }

    @Test
    void underThresholdItDoesNotRewriteAnything() throws Exception {
        String before = Files.readString(projectMemoryFile);

        Map<String, Object> r = call(Map.of(
                "cwd", cwd.toString(),
                "threshold", 50,
                "keepRecent", 2));

        assertThat(r.get("compressed")).isEqualTo(false);
        assertThat((String) r.get("reason")).isEqualTo("under threshold");
        assertThat(Files.readString(projectMemoryFile)).isEqualTo(before);
    }

    @Test
    void aMissingProjectMemoryFileIsReportedNotThrown() {
        try {
            Files.deleteIfExists(projectMemoryFile);
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        Map<String, Object> r = call(Map.of("cwd", cwd.toString(), "force", true));

        assertThat(r.get("ok")).isEqualTo(true);
        assertThat(r.get("compressed")).isEqualTo(false);
        assertThat((String) r.get("reason")).isEqualTo("no file");
    }
}
