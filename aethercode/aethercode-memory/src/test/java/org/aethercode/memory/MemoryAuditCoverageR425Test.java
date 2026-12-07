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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R425 — the two memory-layer rows the downstream's memory article
 * (§4.12) still lists as open, both of them of the same shape: a
 * promise that lived in a TYPE and was never read by any CODE.
 *
 * <ul>
 *   <li>"敏感度标了但不生效" — {@code Sensitivity} has been stored on every
 *       entry since R230, but {@code isHiddenByDefault()} had exactly ONE
 *       caller and it was a test ⇒ a PII entry was injected into the
 *       model prompt like any other, and the {@code filtered-pii} audit
 *       decision had no producer at all.</li>
 *   <li>"审计只覆盖了三种动作" — of the TEN actions the
 *       {@code MemoryAudit.Action} enum advertised, the production path
 *       produced {@code write} / {@code recall} / {@code decay}. The
 *       soft delete in particular was recorded under {@code decay} with
 *       a TOTAL, so the log could say "something was forgotten" and
 *       never which.</li>
 * </ul>
 *
 * <p>★ WHAT THESE ASSERT ★ behaviour, not shape: the label really keeps
 * an entry out of the prompt, the refusal is in the log, and the soft
 * delete names its entries.
 */
class MemoryAuditCoverageR425Test {

    private static final Instant OLD = Instant.now().minus(400, ChronoUnit.DAYS);

    private Path tmp;
    private MemoryAudit audit;

    @BeforeEach
    void setUp() throws IOException {
        tmp = Files.createTempDirectory("memory-audit-r425-");
        audit = new MemoryAudit(tmp.resolve("audit.log"));
        audit.setEnabled(true);
        MemoryAudit.setInstanceForTesting(audit);
    }

    @AfterEach
    void tearDown() throws IOException {
        MemoryAudit.clearForTesting();
        if (tmp != null) {
            Files.walk(tmp)
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignore) {} });
        }
    }

    // ------------------------------------------------------------------
    // the sensitivity label is really read
    // ------------------------------------------------------------------

    @Test
    void aPiiEntry_doesNotReachTheModel(@TempDir Path storeBase) throws Exception {
        LayeredMemoryStore store = newStore(storeBase);
        try {
            FileBackedMemory user = store.userStore();
            FileBackedMemory.MemoryItem pii =
                    user.add("the customer's home address is 1 Main St", "user",
                            List.of("pii"), Sensitivity.PII);
            FileBackedMemory.MemoryItem plain =
                    user.add("the build command is mvn package", "user",
                            List.of("build"), Sensitivity.INTERNAL);

            MemoryLifecycle lc = lifecycle(store);

            List<String> blocked = candidateIds(lc.entryCandidates());
            assertFalse(blocked.contains(pii.id()),
                    "★ a PII entry must not reach the model — the label has been "
                    + "stored since R230 and nothing read it");
            assertTrue(blocked.contains(plain.id()),
                    "the filter must not take the ordinary entries with it");

            List<String> optIn = candidateIds(lc.entryCandidates(true));
            assertTrue(optIn.contains(pii.id()),
                    "★ the explicit opt-in must hand it back — a filter with no "
                    + "escape hatch is a deletion, not a filter");
        } finally {
            close(store);
        }
    }

    @Test
    void theRefusal_isWrittenToTheLog(@TempDir Path storeBase) throws Exception {
        LayeredMemoryStore store = newStore(storeBase);
        try {
            FileBackedMemory user = store.userStore();
            FileBackedMemory.MemoryItem pii =
                    user.add("the customer's home address is 1 Main St", "user",
                            List.of("pii"), Sensitivity.PII);

            MemoryLifecycle lc = lifecycle(store);
            lc.entryCandidates();

            List<String> rows = auditRows();
            assertTrue(rows.stream().anyMatch(r -> r.contains("\"decision\":\"filtered-pii\"")),
                    "★ the refusal must be in the log — the `filtered-pii` decision "
                    + "had NO producer at all");
            assertTrue(rows.stream().anyMatch(r -> r.contains(pii.id())),
                    "the log must NAME the entry that was withheld");
        } finally {
            close(store);
        }
    }

    @Test
    void theLabel_canActuallyBeChanged(@TempDir Path storeBase) throws Exception {
        LayeredMemoryStore store = newStore(storeBase);
        try {
            FileBackedMemory user = store.userStore();
            FileBackedMemory.MemoryItem item =
                    user.add("a plain fact", "user", List.of(), Sensitivity.INTERNAL);
            assertEquals(Sensitivity.INTERNAL, item.sensitivity());

            var updated = store.setSensitivityUser(item.id(), Sensitivity.PII);

            assertTrue(updated.isPresent(), "the label must be settable");
            assertEquals(Sensitivity.PII, updated.get().sensitivity());
            assertEquals(Sensitivity.PII, user.get(item.id()).orElseThrow().sensitivity(),
                    "★ the label must survive the write — otherwise the filter "
                    + "reads a label that was never stored");
        } finally {
            close(store);
        }
    }

    // ------------------------------------------------------------------
    // the soft delete names its entries
    // ------------------------------------------------------------------

    @Test
    void theSoftDelete_writesOneLinePerEntry(@TempDir Path storeBase) throws Exception {
        // three forgettable items: old and never accessed.
        Path dir = storeBase.resolve("agent-memory").resolve(MemoryPaths.sanitize("test-agent"));
        writeOldItems(dir, 3);

        LayeredMemoryStore store = newStore(storeBase);
        try {
            MemoryLifecycle lc = new MemoryLifecycle(
                    "lifecycle-own-id", "test-agent", store,
                    ForgettingPolicy.defaults(), audit,
                    new MemoryLifecycle.Config(true, 60_000L, 100, 2000, 1500, 1, true, true));
            lc.runPeriodicDecay();

            List<String> tombs = auditRows().stream()
                    .filter(r -> r.contains("\"action\":\"tombstone\""))
                    .toList();
            assertEquals(3, tombs.size(),
                    "★ one line PER soft-deleted entry — a total cannot answer "
                    + "'which entries were forgotten?'");
            for (String id : List.of("item-0", "item-1", "item-2")) {
                assertTrue(tombs.stream().anyMatch(r -> r.contains(id)),
                        "the log must name the soft-deleted entry: " + id);
            }
        } finally {
            close(store);
        }
    }

    @Test
    void theDecayReport_carriesTheIds(@TempDir Path storeBase) throws Exception {
        Path dir = storeBase.resolve("agent-memory").resolve(MemoryPaths.sanitize("test-agent"));
        writeOldItems(dir, 2);

        ForgettingPolicy policy = ForgettingPolicy.defaults();
        ForgettingPolicy.Report report =
                policy.runDecayPass(new FileBackedMemory(dir.resolve("ENTRIES.json")),
                        false, Instant.now());

        assertEquals(2, report.tombstoned());
        assertEquals(List.of("item-0", "item-1"), report.tombstonedIds(),
                "★ the report must carry WHICH entries were soft-deleted");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private List<String> candidateIds(List<MemoryRanker.Candidate> candidates) {
        return candidates.stream().map(MemoryRanker.Candidate::id).toList();
    }

    private MemoryLifecycle lifecycle(LayeredMemoryStore store) {
        return new MemoryLifecycle(
                "lifecycle-own-id", "test-agent", store,
                ForgettingPolicy.defaults(), audit,
                MemoryLifecycle.Config.defaults());
    }

    private List<String> auditRows() {
        try {
            Path log = audit.logFile();
            if (!Files.exists(log)) return List.of();
            return Files.readAllLines(log);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LayeredMemoryStore newStore(Path base) {
        return new LayeredMemoryStore(
                base, "test-agent",
                new SessionMemoryStore(base.resolve("sessions.db")),
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP),
                20, 5, true);
    }

    private static void close(LayeredMemoryStore store) {
        try { store.sessionStore().close(); } catch (Exception ignore) {}
    }

    /** {@code n} forgettable items (old, never accessed) in a store file. */
    private static void writeOldItems(Path dir, int n) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) json.append(',');
            json.append("{\"id\":\"item-").append(i).append("\",\"content\":\"c-")
               .append(i).append("\",\"scope\":\"user\",\"tags\":[],")
               .append("\"createdAt\":\"").append(OLD).append("\",\"updatedAt\":\"").append(OLD).append("\",")
               .append("\"sensitivity\":\"INTERNAL\",\"accessCount\":0,")
               .append("\"lastAccessedAt\":\"").append(OLD).append("\"}");
        }
        json.append(']');
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("ENTRIES.json"), json.toString());
    }
}
