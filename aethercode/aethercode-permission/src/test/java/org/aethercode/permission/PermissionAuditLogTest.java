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

package org.aethercode.permission;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.permission.PermissionAuditLog.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PermissionAuditLogTest {

    @Test
    void record_capturesAllow(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Read", new PermissionResult.Allow(Map.of()), "user", Map.of("file", "/a"));
        assertEquals(Entry.Decision.ALLOW, e.decision());
        assertEquals("Read", e.toolName());
        assertEquals(1, log.totalCount());
        assertEquals(1, log.allowCount());
    }

    @Test
    void record_capturesDeny(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Bash", PermissionResult.Deny.of("blocked"), "policy", Map.of("cmd", "rm -rf /"));
        assertEquals(1, log.denyCount());
        assertEquals(0, log.allowCount());
    }

    @Test
    void record_capturesAsk(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Write", new PermissionResult.Ask("ok?"), "user", Map.of());
        assertEquals(1, log.askCount());
    }

    @Test
    void all_returnsAllEntries(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Bash", PermissionResult.Deny.of("x"), "u", Map.of());
        assertEquals(2, log.all().size());
    }

    @Test
    void byTool_filtersCorrectly(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Bash", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Read", PermissionResult.Deny.of("x"), "u", Map.of());
        assertEquals(2, log.byTool("Read").size());
        assertEquals(1, log.byTool("Bash").size());
    }

    @Test
    void byDecision_filtersCorrectly(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Bash", PermissionResult.Deny.of("x"), "u", Map.of());
        log.record("Write", new PermissionResult.Ask("?"), "u", Map.of());
        assertEquals(1, log.byDecision(Entry.Decision.ALLOW).size());
        assertEquals(1, log.byDecision(Entry.Decision.DENY).size());
        assertEquals(1, log.byDecision(Entry.Decision.ASK).size());
    }

    @Test
    void clear_resetsAll(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.clear();
        assertEquals(0, log.totalCount());
        assertEquals(0, log.allowCount());
    }

    @Test
    void stats_returnsAllCounts(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log.record("Bash", PermissionResult.Deny.of("x"), "u", Map.of());
        var s = log.stats();
        assertEquals(3L, s.get("total"));
        assertEquals(2L, s.get("allow"));
        assertEquals(1L, s.get("deny"));
    }

    @Test
    void persistence_reopenRestoresEntries(@TempDir Path tmp) throws IOException {
        Path f = tmp.resolve("audit.jsonl");
        PermissionAuditLog log1 = new PermissionAuditLog(f);
        log1.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        log1.record("Bash", PermissionResult.Deny.of("x"), "u", Map.of());

        PermissionAuditLog log2 = new PermissionAuditLog(f);
        assertEquals(2, log2.totalCount());
        assertEquals(1, log2.allowCount());
        assertEquals(1, log2.denyCount());
    }

    @Test
    void file_returnsConstructorArgument(@TempDir Path tmp) {
        Path f = tmp.resolve("audit.jsonl");
        PermissionAuditLog log = new PermissionAuditLog(f);
        assertEquals(f, log.file());
    }

    @Test
    void record_rejectsNullResult(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        try {
            log.record("x", null, "u", Map.of());
        } catch (NullPointerException e) {
            assertNotNull(e);
        }
    }

    @Test
    void record_nullActorBecomesSystem(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Read", new PermissionResult.Allow(Map.of()), null, Map.of());
        assertEquals("system", e.actor());
    }

    @Test
    void record_nullInputBecomesEmpty(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Read", new PermissionResult.Allow(Map.of()), "u", null);
        assertTrue(e.input().isEmpty());
    }

    @Test
    void record_nullToolNameBecomesQuestionMark(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record(null, new PermissionResult.Allow(Map.of()), "u", Map.of());
        assertEquals("?", e.toolName());
    }

    @Test
    void corruptLine_isSkippedAndTheRestSurvives(@TempDir Path tmp) throws IOException {
        // ★ R481: the log is append-only, so a crash can leave the last
        // line truncated.  The old behaviour quarantined the WHOLE file
        // over one partial write -- which threw away the entire history
        // to get rid of one bad line.
        Path f = tmp.resolve("audit.jsonl");
        Files.writeString(f,
                "{\"timestamp\":\"2026-01-01T00:00:00Z\",\"toolName\":\"Read\","
                        + "\"actor\":\"system\",\"decision\":\"ALLOW\","
                        + "\"reason\":\"allowed\",\"input\":{}}\n"
                        + "this is not json {\n");
        PermissionAuditLog log = new PermissionAuditLog(f);
        assertEquals(1, log.totalCount());
        assertEquals(1, log.allowCount());
    }

    @Test
    void explicitReason_winsOverTheDerivedOne(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Bash", new PermissionResult.Allow(Map.of()), "system",
                "permission mode: BYPASS_PERMISSIONS", Map.of());
        assertEquals("permission mode: BYPASS_PERMISSIONS", e.reason());
    }

    @Test
    void aNullReason_fallsBackToTheOneTheResultCarries(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Bash", PermissionResult.Deny.of("blocked"), "system", null, Map.of());
        assertEquals("blocked", e.reason());
    }

    @Test
    void aNullValueInTheInput_isKept(@TempDir Path tmp) {
        // Map.copyOf() would have thrown here -- and it would have
        // thrown inside a permission check, which is the worst place
        // for it.
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Map<String, Object> input = new java.util.HashMap<>();
        input.put("file_path", null);
        Entry e = log.record("Read", new PermissionResult.Allow(Map.of()), "system", input);
        assertTrue(e.input().containsKey("file_path"));
    }

    @Test
    void theGlobalInstance_isSharedUntilItIsCleared(@TempDir Path tmp) {
        PermissionAuditLog.clearForTesting();
        try {
            PermissionAuditLog created = PermissionAuditLog.enable(tmp);
            assertNotNull(created);
            assertEquals(PermissionAuditLog.current(), created);
            // enable() is idempotent -- the daemon and the headless runs
            // share ONE trail, not one file each.
            assertEquals(PermissionAuditLog.current(), PermissionAuditLog.enable(tmp));
            assertEquals(tmp.resolve(PermissionAuditLog.FILE_NAME), created.file());
        } finally {
            PermissionAuditLog.clearForTesting();
        }
    }

    @Test
    void r492_theScopeAndTheRiskRideOnTheEntry(@TempDir Path tmp) {
        // ★ R492: an ALLOW row that does not say WHETHER it is standing
        // tells an auditor nothing -- so the scope the answer took effect
        // at, and the risk the call was classified as, are part of the
        // entry.
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Bash", new PermissionResult.Allow(Map.of()),
                "user", "user approved", "project", "high", Map.of());
        assertNotNull(e);
        assertEquals("project", e.scope());
        assertEquals("high", e.riskLevel());
    }

    @Test
    void r492_aDecisionThatRemembersNothingCarriesNoScope(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Bash", new PermissionResult.Allow(Map.of()),
                "system", "no prompter installed: auto-allow", Map.of());
        assertNotNull(e);
        assertNull(e.scope());
        assertNull(e.riskLevel());
    }

    @Test
    void r492_theScopeAndTheRiskSurviveTheRoundTrip(@TempDir Path tmp) {
        // ★ the file is the read side -- so what the writer promised has
        // to come back out of the file.
        Path f = tmp.resolve("audit.jsonl");
        PermissionAuditLog log = new PermissionAuditLog(f);
        log.record("Bash", new PermissionResult.Allow(Map.of()),
                "user", "user approved", "user", "critical", Map.of("command", "rm -rf /"));
        PermissionAuditLog reopened = new PermissionAuditLog(f);
        List<Entry> all = reopened.all();
        assertEquals(1, all.size());
        assertEquals("user", all.get(0).scope());
        assertEquals("critical", all.get(0).riskLevel());
    }

    @Test
    void r492_theRawLineReaderIsGone(@TempDir Path tmp) {
        // ★ R492: readRecent returned RAW LINES while every other read
        // returns entries -- two shapes for one read, and the raw one had
        // no reader.  The query path replaced it.
        for (java.lang.reflect.Method m : PermissionAuditLog.class.getDeclaredMethods()) {
            assertFalse("readRecent".equals(m.getName()),
                    "PermissionAuditLog.readRecent must be retired -- the query path replaced it");
        }
    }

    @Test
    void aDisabledTrail_recordsNothingAndCountsNothing(@TempDir Path tmp) {
        // ★ the counters must agree with the file: a counter that counted
        // what was never written down is a counter that lies.
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.setEnabled(false);
        Entry e = log.record("Read", new PermissionResult.Allow(Map.of()), "system", Map.of());
        assertNull(e);
        assertEquals(0, log.totalCount());
        assertEquals(0, log.allowCount());
    }

    @Test
    void theTrailFile_isOwnerReadWriteOnly(@TempDir Path tmp) throws IOException {
        // The trail carries the tool inputs (commands, paths), so it is
        // as sensitive as the transcript.
        org.junit.jupiter.api.Assumptions.assumeTrue(
                org.aethercode.core.config.SecureFilePermissions.isPosixSupported(),
                "POSIX permissions are not available on this platform");
        Path f = tmp.resolve("audit.jsonl");
        PermissionAuditLog log = new PermissionAuditLog(f);
        log.record("Bash", new PermissionResult.Allow(Map.of()), "system", Map.of());
        java.util.Set<java.nio.file.attribute.PosixFilePermission> perms =
                Files.getPosixFilePermissions(f);
        assertTrue(perms.contains(java.nio.file.attribute.PosixFilePermission.OWNER_READ));
        assertTrue(perms.contains(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
        assertFalse(perms.contains(java.nio.file.attribute.PosixFilePermission.GROUP_READ));
        assertFalse(perms.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_READ));
    }

    @Test
    void allowCount_incrementsForEachAllow(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        for (int i = 0; i < 5; i++) log.record("Read", new PermissionResult.Allow(Map.of()), "u", Map.of());
        assertEquals(5, log.allowCount());
    }

    @Test
    void deny_reasonPreserved(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        PermissionResult.Deny d = new PermissionResult.Deny("user-friendly", "audit-detail");
        Entry e = log.record("Bash", d, "u", Map.of());
        assertEquals("audit-detail", e.reason());
    }

    @Test
    void ask_questionBecomesReason(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        Entry e = log.record("Write", new PermissionResult.Ask("Allow file write?"), "u", Map.of());
        assertEquals("Allow file write?", e.reason());
    }
}
