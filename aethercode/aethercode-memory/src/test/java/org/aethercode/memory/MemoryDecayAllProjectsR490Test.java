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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R490: the decay reaches EVERY project scope, not only the current one.
 *
 * <p>★ THE GAP ★ the register's row 141 said the decay pass covered two
 * scopes: the USER scope, and the PROJECT scope of the cwd the engine was
 * working in.  A user who has worked in ten projects therefore had only the
 * LAST one's project memory ever forgotten -- and the impression "memories
 * fade on their own" was true for half the scopes.
 *
 * <p>★ WHY THE LIST IS NOT IN THIS MODULE ★ the PROJECT scope's memory lives
 * INSIDE each project ({@code <cwd>/.aethercode/agent-memory/<agentType>}),
 * so the memory base cannot be scanned for "which projects exist".  The
 * daemon hands the lifecycle the list (the session index knows every cwd
 * that has a session) -- and hands it as a SUPPLIER, because the daemon
 * learns about another project while it runs.
 *
 * <p>★ WHAT IS PINNED HERE ★ the MEANING, not the shape:
 *
 * <ul>
 *   <li>two projects with memory => one pass soft-deletes from BOTH;</li>
 *   <li>with no source installed the behaviour is what it was (the current
 *       project only) -- the change does not reach projects nobody named;</li>
 *   <li>a project with NO memory is skipped AND ITS DIRECTORY IS NOT
 *       CREATED -- a decay pass must not create the things it looks at;</li>
 *   <li>the audit line names the project the entry came from.</li>
 * </ul>
 *
 * <p>★ THE OLD ENTRY IS WRITTEN TO DISK ★ an entry has to be old enough to
 * be below the threshold AND past the grace window, and the store stamps
 * {@code updatedAt} when it writes.  So the test writes the entries file
 * the way the store writes it -- one JSON object per entry, with an
 * {@code updatedAt} six years in the past.
 */
class MemoryDecayAllProjectsR490Test {

    private static final String AGENT = "test-agent";

    private LayeredMemoryStore store;

    private static LayeredMemoryStore newStore(Path tmp) {
        return new LayeredMemoryStore(
                tmp, AGENT,
                new SessionMemoryStore(tmp.resolve("sessions.db")),
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP),
                20, 5, true);
    }

    private MemoryLifecycle newLifecycle(Path tmp, MemoryAudit audit) {
        store = newStore(tmp);
        return new MemoryLifecycle("lifecycle-r490", AGENT, store,
                ForgettingPolicy.defaults(), audit,
                new MemoryLifecycle.Config(true, 60_000L, 100, 2000, 1500, 1, true, true));
    }

    private void tearDown(MemoryLifecycle lc) {
        if (lc != null) lc.stop();
        if (store != null) {
            try { store.sessionStore().close(); } catch (Exception ignore) { }
        }
    }

    /**
     * Write one OLD entry into a project's memory, the way the store writes
     * it: the entries live in {@code ENTRIES.json} next to the project.
     *
     * <p>★ THE FILE IS WRITTEN BEFORE THE STORE OPENS IT ★ the store opens
     * a project's file the first time it is asked for, and it reads it then.
     */
    private static void writeOldEntry(Path project) throws Exception {
        Path dir = project.resolve(".aethercode").resolve("agent-memory").resolve(AGENT);
        Files.createDirectories(dir);
        String json = "[{\"id\":\"old-1\","
                + "\"content\":\"a note from six years ago\","
                + "\"scope\":\"note\","
                + "\"tags\":[],"
                + "\"createdAt\":\"2020-01-01T00:00:00Z\","
                + "\"updatedAt\":\"2020-01-01T00:00:00Z\"}]";
        Files.writeString(dir.resolve(MemoryPaths.ENTRIES_FILENAME), json);
    }

    /**
     * A project store that cannot be read: a JSON array with a null
     * element -- the shape a truncated or half-written file leaves
     * behind.  The store loads it (the file is valid JSON), and the
     * decay pass trips over the null entry.
     */
    private static void writeCorruptEntry(Path project) throws Exception {
        Path dir = project.resolve(".aethercode").resolve("agent-memory").resolve(AGENT);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(MemoryPaths.ENTRIES_FILENAME), "[null]");
    }

    /** how many entries a project's store still holds. */
    private int liveEntries(Path project) {
        return store.publicProjectStore(project.toString()).all().size();
    }

    @Test
    void onePassSoftDeletesFromEveryKnownProject(@TempDir Path tmp) throws Exception {
        Path p1 = tmp.resolve("p1");
        Path p2 = tmp.resolve("p2");
        writeOldEntry(p1);
        writeOldEntry(p2);

        MemoryLifecycle lc = newLifecycle(tmp, null);
        try {
            lc.setProjectCwd(p1.toString());
            lc.setProjectScopeSource(() -> List.of(p1.toString(), p2.toString()));

            lc.runDecayPassNow();

            assertThat(liveEntries(p1))
                    .as("★ the CURRENT project decays -- that was always true")
                    .isZero();
            assertThat(liveEntries(p2))
                    .as("★ and now the OTHER projects decay too -- before R490 a "
                        + "second project's memory was never forgotten")
                    .isZero();
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void withNoSourceInstalledOnlyTheCurrentProjectDecays(@TempDir Path tmp) throws Exception {
        Path p1 = tmp.resolve("p1");
        Path p2 = tmp.resolve("p2");
        writeOldEntry(p1);
        writeOldEntry(p2);

        MemoryLifecycle lc = newLifecycle(tmp, null);
        try {
            lc.setProjectCwd(p1.toString());
            // ★ NO SOURCE ★ the behaviour must be exactly what it was: a
            // lifecycle that nobody told about the other projects must not
            // start reaching into them.

            lc.runDecayPassNow();

            assertThat(liveEntries(p1)).isZero();
            assertThat(liveEntries(p2))
                    .as("★ a project nobody named must not be touched")
                    .isEqualTo(1);
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void aProjectWithNoMemoryIsSkippedAndItsDirectoryIsNotCreated(@TempDir Path tmp) {
        Path empty = tmp.resolve("never-used");

        MemoryLifecycle lc = newLifecycle(tmp, null);
        try {
            lc.setProjectScopeSource(() -> List.of(empty.toString()));

            lc.runDecayPassNow();

            assertThat(Files.exists(empty.resolve(".aethercode")))
                    .as("★ a decay pass must not create the things it looks at -- "
                        + "the store creates the directory it opens, so walking "
                        + "old projects would leave empty project directories "
                        + "behind")
                    .isFalse();
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void aBrokenProjectDoesNotStarveTheOthers(@TempDir Path tmp) throws Exception {
        Path good1 = tmp.resolve("good1");
        Path broken = tmp.resolve("broken");
        Path good2 = tmp.resolve("good2");
        writeOldEntry(good1);
        writeCorruptEntry(broken);
        writeOldEntry(good2);

        MemoryLifecycle lc = newLifecycle(tmp, null);
        try {
            lc.setProjectCwd(good1.toString());
            // ★ THE ORDER IS THE POINT ★ the broken project sits BETWEEN
            // two good ones.  Before this round the whole pass was wrapped
            // in ONE try/catch, so the broken project ended the pass -- and
            // the next pass hit it and ended again, so the project AFTER
            // it was never decayed.  => ⇒ the projects are isolated.
            lc.setProjectScopeSource(() -> List.of(broken.toString(), good2.toString()));

            lc.runDecayPassNow();

            assertThat(liveEntries(good2))
                    .as("★ one broken project must not cost the others their decay")
                    .isZero();
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void theAuditLineNamesTheProjectTheEntryCameFrom(@TempDir Path tmp) throws Exception {
        Path p1 = tmp.resolve("p1");
        writeOldEntry(p1);
        Path auditFile = tmp.resolve("audit.jsonl");

        MemoryAudit audit = new MemoryAudit(auditFile);
        MemoryLifecycle lc = newLifecycle(tmp, audit);
        try {
            lc.setProjectCwd(p1.toString());
            lc.setProjectScopeSource(() -> List.of(p1.toString()));

            lc.runDecayPassNow();
            audit.flush();

            // ★ THE LINE IS READ AS JSON, NOT AS TEXT ★ the audit log is
            //   JSON lines, and a Windows path inside a JSON string is
            //   ESCAPED ("C:\\Users\\...") => ⇒ a plain text "contains"
            //   would be reading the escaping, not the value.  (This
            //   assertion failed exactly that way on its first run: the
            //   product had written the right thing and the test could
            //   not see it.)
            ObjectMapper mapper = new ObjectMapper();
            List<String> scopeLabels = new ArrayList<>();
            for (String line : Files.readAllLines(auditFile)) {
                if (line.isBlank()) continue;
                JsonNode row = mapper.readTree(line);
                if (!"tombstone".equals(row.path("action").asText())) continue;
                scopeLabels.add(row.path("meta").path("scope").asText());
            }

            assertThat(scopeLabels)
                    .as("★ the audit line has to say WHICH project the entry "
                        + "came from -- with several projects a flat label "
                        + "cannot be read")
                    .contains("project:" + p1.toString());
        } finally {
            tearDown(lc);
        }
    }
}
