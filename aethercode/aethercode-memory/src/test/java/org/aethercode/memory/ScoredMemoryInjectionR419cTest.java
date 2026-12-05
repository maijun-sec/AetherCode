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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419c — the forgetting policy scored a set the model never saw.
 *
 * <p>The scored set is the {@code FileBackedMemory} entries in
 * {@code MEMORY.md}; the seen set is the other {@code .md} files under the
 * memory dir. {@code MemoryRecall.candidates（原 scan）} skips {@code MEMORY.md} BY NAME, and
 * the only class that read it ({@code MemoryPromptBuilder}) had no
 * production caller. So the policy scored entries nobody read and tombstoned
 * entries nobody had seen — a policy with no subject.
 *
 * <p>These tests pin the three properties that close that gap:
 * <ol>
 *   <li>the scored set IS the injected set (the entries come back);</li>
 *   <li>being injected counts as an access (the counter moves) — but only
 *       the first time in a session, otherwise a fixed always-on block would
 *       inflate the counter with the turn count;</li>
 *   <li>a fresh entry can never be starved by the entries that were
 *       surfaced before it (the exploration slot).</li>
 * </ol>
 */
class ScoredMemoryInjectionR419cTest {

    private Path tmp;
    private LayeredMemoryStore store;
    private SessionMemoryStore session;
    private MemoryAudit audit;
    private MemoryLifecycle lifecycle;
    private Path projectCwd;

    @BeforeEach
    void setUp() throws Exception {
        tmp = Files.createTempDirectory("memory-r419c-");
        session = new SessionMemoryStore(tmp.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = p -> java.util.Optional.empty();
        store = new LayeredMemoryStore(tmp.resolve("base"), "test-agent", session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
        audit = new MemoryAudit(tmp.resolve("audit.log"));
        audit.setEnabled(true);
        MemoryAudit.setInstanceForTesting(audit);
        projectCwd = tmp.resolve("projA");
        Files.createDirectories(projectCwd);
        MemoryLifecycle.Config cfg = new MemoryLifecycle.Config(
                true, 50L /*decayIntervalMs*/, 100, 2000, 1500, 1, true, true);
        lifecycle = new MemoryLifecycle("sess-r419c", "test-agent", store,
                ForgettingPolicy.defaults(), audit, cfg);
        lifecycle.setProjectCwd(projectCwd.toString());
    }

    @AfterEach
    void tearDown() throws Exception {
        if (lifecycle != null) lifecycle.stop();
        MemoryAudit.clearForTesting();
        if (session != null) session.close();
        if (tmp != null) {
            Files.walk(tmp)
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignore) {} });
        }
    }

    @Test
    void emptyStore_yieldsNothing() {
        var hits = lifecycle.recallScoredEntries(Set.of(), 8);
        assertTrue(hits.isEmpty());
        assertEquals("", MemoryLifecycle.renderScoredSection(hits));
    }

    @Test
    void userEntry_isScoredAndSurfaced() {
        var item = store.userStore().add("the user prefers dark mode", "user", List.of());

        var hits = lifecycle.recallScoredEntries(Set.of(), 8);

        assertEquals(1, hits.size());
        assertEquals(item.id(), hits.get(0).item().id());
        assertEquals("user", hits.get(0).scope());
        // being put in front of the model IS an access
        assertEquals(1, store.userStore().get(item.id()).orElseThrow().accessCount());
    }

    @Test
    void alreadySurfacedEntry_isNotTouchedAgain() {
        var item = store.userStore().add("the user prefers dark mode", "user", List.of());

        // the second turn of the same session: the entry is shown again,
        // but the counter must not move — the section is a fixed always-on
        // block, so a per-turn bump would measure the turn count.
        lifecycle.recallScoredEntries(Set.of(), 8);
        lifecycle.recallScoredEntries(Set.of(item.id()), 8);

        assertEquals(1, store.userStore().get(item.id()).orElseThrow().accessCount());
    }

    @Test
    void explorationSlot_givesAFreshEntryAChance() {
        var used = store.userStore().add("an old but heavily used fact", "user", List.of());
        for (int i = 0; i < 5; i++) store.userStore().touch(used.id());
        var fresh = store.userStore().add("a brand new fact", "user", List.of());

        // k=2 => one slot by score + one reserved for a never-surfaced entry
        var hits = lifecycle.recallScoredEntries(Set.of(), 2);

        List<String> ids = hits.stream().map(h -> h.item().id()).toList();
        assertTrue(ids.contains(used.id()), "the highest-scoring entry is selected");
        assertTrue(ids.contains(fresh.id()),
                "a never-surfaced entry must not be starved by the ones surfaced before it");
        assertEquals(1, store.userStore().get(fresh.id()).orElseThrow().accessCount());
    }

    @Test
    void staleEntry_isNotInjected() throws Exception {
        // a policy whose recency half-life is 1ms: an entry that was never
        // surfaced has recency ~0 and drops below the soft-delete floor.
        MemoryLifecycle fast = new MemoryLifecycle("sess-fast", "test-agent", store,
                new ForgettingPolicy(0.5, 0.3, 0.2, 1L, 0.05, 0.01, 7),
                audit, MemoryLifecycle.Config.defaults());
        try {
            store.userStore().add("a stale fact", "user", List.of());
            Thread.sleep(30);

            var hits = fast.recallScoredEntries(Set.of(), 8);

            assertTrue(hits.isEmpty(),
                    "do not put in front of the model what the policy is about to forget");
        } finally {
            fast.stop();
        }
    }

    @Test
    void projectScopeEntry_isIncluded() {
        var item = store.publicProjectStore(projectCwd.toString())
                .add("this project uses Java 21", "project", List.of());

        var hits = lifecycle.recallScoredEntries(Set.of(), 8);

        assertEquals(1, hits.size());
        assertEquals("project", hits.get(0).scope());
        assertEquals(1, store.publicProjectStore(projectCwd.toString())
                .get(item.id()).orElseThrow().accessCount());
    }

    @Test
    void renderedSection_carriesTheContentButNoDepth2Header() {
        store.userStore().add("the user prefers dark mode", "user", List.of());

        var hits = lifecycle.recallScoredEntries(Set.of(), 8);
        String rendered = MemoryLifecycle.renderScoredSection(hits);

        assertTrue(rendered.contains("the user prefers dark mode"), rendered);
        // the engine counts "## " headers to report "recalled N memory
        // file(s)" — a section heading at that depth would be miscounted.
        for (String line : rendered.split("\n", -1)) {
            assertFalse(line.startsWith("## "), "depth-2 header would be miscounted: " + line);
        }
    }

    @Test
    void nullStore_isSafe() {
        MemoryLifecycle bare = new MemoryLifecycle("sess-bare", "test-agent", null,
                ForgettingPolicy.defaults(), audit, MemoryLifecycle.Config.defaults());
        try {
            assertTrue(bare.recallScoredEntries(Set.of(), 8).isEmpty());
        } finally {
            bare.stop();
        }
    }
}
