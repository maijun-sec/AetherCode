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

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.permission.PermissionAuditLog.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ★ R492: WHAT A PERMISSION-AUDIT QUERY MEANS ★
 *
 * <p>The permission trail was written on every tool call and read back
 * by nothing in the product.  This pins the query that replaced the
 * hand-editing:
 * <ul>
 *   <li>the order is newest first (the trail's own order is append-only,
 *       which is the wrong order for a reader);</li>
 *   <li>every filter is optional, and an absent one is no constraint;</li>
 *   <li>a filter on a value a row does not carry matches nothing (a
 *       missing risk is not a wildcard);</li>
 *   <li>the limit is clamped here, not at the transport.</li>
 * </ul>
 */
class PermissionAuditQueryTest {

    private static PermissionAuditLog.Entry entry(
            Instant ts, String tool, String actor, PermissionAuditLog.Entry.Decision decision,
            String scope, String risk) {
        return new PermissionAuditLog.Entry(
                ts, tool, actor, decision, "because", scope, risk, Map.of("command", "ls"));
    }

    private static Instant at(long epochSecond) {
        return Instant.ofEpochSecond(epochSecond);
    }

    @Test
    void apply_returnsTheNewestFirst(@TempDir Path tmp) {
        PermissionAuditLog log = new PermissionAuditLog(tmp.resolve("audit.jsonl"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "system", "ok", null, null, Map.of());
        log.record("Bash", new PermissionResult.Allow(Map.of()), "user", "ok", "project", "high", Map.of());
        List<Entry> all = log.all();

        List<Entry> rows = PermissionAuditQuery.of().apply(all);
        assertEquals(2, rows.size());
        assertEquals("Bash", rows.get(0).toolName());
        assertEquals("Read", rows.get(1).toolName());
    }

    @Test
    void aFilterOnTheToolKeepsOnlyThatTool() {
        List<Entry> all = List.of(
                entry(at(10), "Read", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, "project", "high"),
                entry(at(30), "Bash", "user", PermissionAuditLog.Entry.Decision.DENY, null, null));

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("tool", "Bash")).apply(all);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(e -> "Bash".equals(e.toolName())));
    }

    @Test
    void aFilterOnTheDecisionKeepsOnlyThatDecision() {
        List<Entry> all = List.of(
                entry(at(10), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, "project", "high"),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.DENY, null, null));

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("decision", "allow")).apply(all);
        assertEquals(1, rows.size());
        assertEquals(PermissionAuditLog.Entry.Decision.ALLOW, rows.get(0).decision());
    }

    @Test
    void aFilterOnTheRiskMatchesOnlyRowsThatCarryIt() {
        List<Entry> all = List.of(
                entry(at(10), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, "project", "high"));

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("risk", "high")).apply(all);
        assertEquals(1, rows.size());
        assertEquals("high", rows.get(0).riskLevel());
    }

    @Test
    void aFilterOnTheScopeKeepsOnlyTheStandingOnes() {
        List<Entry> all = List.of(
                entry(at(10), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, "project", "high"));

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("scope", "project")).apply(all);
        assertEquals(1, rows.size());
        assertEquals("project", rows.get(0).scope());
    }

    @Test
    void aFilterOnTheActorKeepsOnlyThatActor() {
        List<Entry> all = List.of(
                entry(at(10), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.ALLOW, "project", "high"));

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("actor", "user")).apply(all);
        assertEquals(1, rows.size());
        assertEquals("user", rows.get(0).actor());
    }

    @Test
    void theTimeBoundsAreInclusive() {
        List<Entry> all = List.of(
                entry(at(100), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(200), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(300), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null));

        List<Entry> rows = PermissionAuditQuery.fromParams(
                Map.of("sinceMs", 200_000L, "untilMs", 300_000L)).apply(all);
        assertEquals(2, rows.size());
    }

    @Test
    void anAbsentFilterIsNoConstraint() {
        List<Entry> all = List.of(
                entry(at(10), "Read", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "user", PermissionAuditLog.Entry.Decision.DENY, "project", "high"));

        assertEquals(2, PermissionAuditQuery.of().apply(all).size());
        // ★ a blank filter is the same as an absent one -- a query that
        // returns nothing because a filter was spelled wrong looks
        // exactly like a query that found nothing.
        assertEquals(2, PermissionAuditQuery.fromParams(Map.of("tool", "  ")).apply(all).size());
    }

    @Test
    void theLimitIsClamped() {
        assertEquals(PermissionAuditQuery.DEFAULT_LIMIT,
                new PermissionAuditQuery(0, null, null, null, null, null, null, null).limit());
        assertEquals(PermissionAuditQuery.MAX_LIMIT,
                new PermissionAuditQuery(99_999, null, null, null, null, null, null, null).limit());
    }

    @Test
    void theLimitCapsTheRows() {
        List<Entry> all = List.of(
                entry(at(10), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(20), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null),
                entry(at(30), "Bash", "system", PermissionAuditLog.Entry.Decision.ALLOW, null, null));

        List<Entry> rows = new PermissionAuditQuery(2, null, null, null, null, null, null, null).apply(all);
        assertEquals(2, rows.size());
        assertEquals(30L, rows.get(0).timestamp().getEpochSecond());
    }

    @Test
    void anUnreadableParameterIsIgnoredRatherThanFatal() {
        // ★ a query with a typo in one filter still answers the rest of
        // the question -- the filters that were understood still apply.
        PermissionAuditQuery q = PermissionAuditQuery.fromParams(
                Map.of("limit", "not-a-number", "tool", "Bash"));
        assertEquals(PermissionAuditQuery.DEFAULT_LIMIT, q.limit());
        assertEquals("Bash", q.tool());
    }

    @Test
    void theWireNamesAreTheOnesTheQueryFiltersOn() {
        // ★ the parameter names live with the query, so the wire and
        // the semantics cannot drift apart.
        PermissionAuditQuery q = PermissionAuditQuery.fromParams(Map.of(
                "tool", "Bash",
                "decision", "allow",
                "actor", "user",
                "risk", "high",
                "scope", "project",
                "sinceMs", 1L,
                "untilMs", 2L));
        assertEquals("Bash", q.tool());
        assertEquals("allow", q.decision());
        assertEquals("user", q.actor());
        assertEquals("high", q.risk());
        assertEquals("project", q.scope());
        assertEquals(1L, q.sinceMs());
        assertEquals(2L, q.untilMs());
    }

    @Test
    void theQueryReadsTheRowsTheTrailHolds(@TempDir Path tmp) {
        // ★ the end-to-end shape: a trail on disk, a query over it.
        Path f = tmp.resolve("audit.jsonl");
        PermissionAuditLog log = new PermissionAuditLog(f);
        log.record("Bash", new PermissionResult.Allow(Map.of()), "user",
                "user approved", "project", "high", Map.of("command", "rm -rf /"));
        log.record("Read", new PermissionResult.Allow(Map.of()), "system",
                "no prompter installed: auto-allow", Map.of());

        List<Entry> rows = PermissionAuditQuery.fromParams(Map.of("risk", "high")).apply(log.all());
        assertEquals(1, rows.size());
        Entry row = rows.get(0);
        assertNotNull(row.scope());
        assertEquals("project", row.scope());
        assertEquals("high", row.riskLevel());
        assertFalse(row.input().isEmpty());
    }
}
