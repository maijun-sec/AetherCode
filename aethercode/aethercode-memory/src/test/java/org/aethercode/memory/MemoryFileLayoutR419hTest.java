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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419h — one filename, two conventions.
 *
 * <p>{@code MEMORY.md} was BOTH the agent's markdown INDEX (the
 * entrypoint) and the {@link FileBackedMemory} JSON array (the
 * structured entries). Whichever wrote last destroyed the other: adding
 * one memory entry rewrote the agent's index, and the agent's index
 * rewrite wiped the entries. The same name was also why the scored set
 * and the seen set could never overlap — {@code MemoryRecall.candidates（原 scan）}
 * skips {@code MEMORY.md} by name.
 *
 * <p>These tests pin the layout that ends the collision:
 * <ol>
 *   <li>the entries have their own file, distinct from the entrypoint;</li>
 *   <li>a legacy store AT the entrypoint path is migrated — and only
 *       when it really is the store's JSON (an agent's markdown index
 *       must survive untouched);</li>
 *   <li>the layered store writes the entries file and leaves the index
 *       alone;</li>
 *   <li>the recall does not hand back the project memory file, which
 *       the engine injects on its own.</li>
 * </ol>
 */
class MemoryFileLayoutR419hTest {

    private Path tmp;

    @BeforeEach
    void setUp() throws Exception {
        tmp = Files.createTempDirectory("memory-r419h-");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (tmp != null) {
            Files.walk(tmp)
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignore) {} });
        }
    }

    // ----------------------------------------------------------------
    // 1. the entries file is NOT the entrypoint
    // ----------------------------------------------------------------

    @Test
    void theEntriesFileIsNotTheEntrypoint() {
        Path dir = tmp.resolve("agent");
        Path entrypoint = MemoryPaths.entrypoint(dir);
        Path entries = MemoryPaths.entries(dir);

        assertNotEquals(entrypoint, entries,
                "the structured entries and the markdown index must not share a path");
        assertEquals("MEMORY.md", MemoryPaths.ENTRYPOINT_NAME);
        assertEquals("ENTRIES.json", MemoryPaths.ENTRIES_FILENAME);
        assertTrue(entrypoint.getFileName().toString().endsWith(".md"));
        assertTrue(entries.getFileName().toString().endsWith(".json"));
    }

    // ----------------------------------------------------------------
    // 2. the legacy layout is migrated
    // ----------------------------------------------------------------

    @Test
    void aLegacyJsonStoreIsMigratedToTheEntriesFile() throws Exception {
        Path dir = tmp.resolve("agent");
        Files.createDirectories(dir);

        // a store from BEFORE the rename: it lived AT the entrypoint path
        FileBackedMemory legacy = new FileBackedMemory(MemoryPaths.entrypoint(dir));
        legacy.add("the user prefers dark mode", "user", List.of());
        assertTrue(Files.exists(MemoryPaths.entrypoint(dir)),
                "precondition: the legacy store wrote the entrypoint path");

        // the store is now opened at the NEW path
        FileBackedMemory store = new FileBackedMemory(MemoryPaths.entries(dir));

        assertEquals(1, store.size(), "the entry must survive the migration");
        assertEquals("the user prefers dark mode", store.all().get(0).content());
        assertFalse(Files.exists(MemoryPaths.entrypoint(dir)),
                "the legacy file was moved, not copied");
        assertTrue(Files.exists(MemoryPaths.entries(dir)));
    }

    @Test
    void anAgentsMarkdownIndexIsNOTMigrated() throws Exception {
        Path dir = tmp.resolve("agent");
        Files.createDirectories(dir);
        Path index = MemoryPaths.entrypoint(dir);
        String markdown = "# Memory index\n\n- `prefs.md` — how the user likes things\n";
        Files.writeString(index, markdown);

        FileBackedMemory store = new FileBackedMemory(MemoryPaths.entries(dir));

        assertEquals(0, store.size());
        assertTrue(Files.exists(index),
                "the agent's index is not the store's JSON — it must stay where it is");
        assertEquals(markdown, Files.readString(index),
                "the agent's index must not be rewritten");
        assertFalse(Files.exists(MemoryPaths.entries(dir)),
                "no entries file is created for an index that has no entries");
    }

    @Test
    void anExistingEntriesFileWinsOverTheLegacyFile() throws Exception {
        Path dir = tmp.resolve("agent");
        Files.createDirectories(dir);

        // the new file is already there
        FileBackedMemory current = new FileBackedMemory(MemoryPaths.entries(dir));
        current.add("the current entry", "user", List.of());

        // and a stale legacy file shows up next to it
        Files.writeString(MemoryPaths.entrypoint(dir),
                "[{\"id\":\"stale\",\"content\":\"stale entry\"}]");

        FileBackedMemory store = new FileBackedMemory(MemoryPaths.entries(dir));

        assertEquals(1, store.size());
        assertEquals("the current entry", store.all().get(0).content());
        assertTrue(Files.exists(MemoryPaths.entrypoint(dir)),
                "the legacy file is not touched when the new file already exists");
    }

    // ----------------------------------------------------------------
    // 3. the layered store writes the entries file
    // ----------------------------------------------------------------

    @Test
    void theLayeredStoreWritesTheEntriesFileAndLeavesTheIndexAlone() throws Exception {
        Path base = tmp.resolve("base");
        Path agentDir = base.resolve("agent-memory").resolve("test-agent");
        Files.createDirectories(agentDir);
        Path index = MemoryPaths.entrypoint(agentDir);
        String markdown = "# Memory index\n\n- `prefs.md` — the user's preferences\n";
        Files.writeString(index, markdown);

        SessionMemoryStore session = new SessionMemoryStore(tmp.resolve("sessions.db"));
        try {
            ProjectMemoryCompressor.ChatClient noop = p -> java.util.Optional.empty();
            LayeredMemoryStore store = new LayeredMemoryStore(base, "test-agent", session,
                    new ProjectMemoryCompressor(noop), 50, 10, true);

            store.userStore().add("the user prefers dark mode", "user", List.of());

            Path entriesFile = MemoryPaths.entries(agentDir);
            assertTrue(Files.exists(entriesFile),
                    "the structured entries go to their own file");
            assertEquals(markdown, Files.readString(index),
                    "the agent's index is untouched by an entry write");
            assertTrue(Files.readString(entriesFile).contains("the user prefers dark mode"));
        } finally {
            session.close();
        }
    }

    // ----------------------------------------------------------------
    // 4. the recall does not return the project memory file
    // ----------------------------------------------------------------

    @Test
    void theRecallDoesNotReturnTheProjectMemoryFile() throws Exception {
        Path dir = tmp.resolve("agent");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(ProjectMemoryStore.FILENAME),
                "# Project memory\n\nthis project uses Java 21\n");
        Files.writeString(dir.resolve("prefs.md"),
                "# Preferences\n\nthe user prefers dark mode\n");

        List<MemoryRecall.RecalledFile> recalled =
                new MemoryRecall().recall(dir, "dark mode", List.of(), List.of());

        assertTrue(recalled.stream().anyMatch(f -> f.name.equals("prefs.md")),
                "the topic file must still be recalled");
        assertFalse(recalled.stream().anyMatch(f -> f.name.equals(ProjectMemoryStore.FILENAME)),
                "the project memory file is injected by the engine on its own — "
                        + "recalling it here would put the same content in the prompt twice");
    }
}
