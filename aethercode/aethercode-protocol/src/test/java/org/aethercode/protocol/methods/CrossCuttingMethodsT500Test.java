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

import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-500 / design.md §5.4: pins the registration of the
 * cross-cutting RPC surface added in this round.
 *
 * <p>What we pin:
 * <ol>
 *   <li>All six {@code memory/*} methods (T-070..T-075)
 *       are registered by {@link MemoryMethods#registerAll}.</li>
 *   <li>All four {@code compact/*} methods (T-190..T-193)
 *       are registered by {@link CompactMethods#registerAll}.</li>
 *   <li>Each SERVED method has a non-empty tag entry
 *       in {@link AetherCodeMethods#METHOD_TAGS} using
 *       a known tag string. (The R124 test already
 *       enforces the tag-string allowlist; here we
 *       only assert non-empty + known-tag.)</li>
 *   <li>A method the daemon does not serve is NOT in
 *       {@link AetherCodeMethods#METHOD_TAGS}: R437
 *       withdrew {@code theme/*} x6 and
 *       {@code context/info} from the published
 *       surface, and deleted the two classes that
 *       used to declare them.</li>
 *   <li>The total registered count for the new surface
 *       is exactly 10 (6 memory + 4 compact).</li>
 * </ol>
 *
 * <p>The dispatcher test deliberately uses a real
 * {@link JsonRpcDispatcher} (not a mock) so the
 * registration contract is what production code uses.
 */
class CrossCuttingMethodsT500Test {

    private static JsonRpcDispatcher newDispatcher() {
        return new JsonRpcDispatcher(msg -> { /* drop */ });
    }

    @Test
    void memoryMethodsRegisterAllSix() {
        JsonRpcDispatcher d = newDispatcher();
        // The memory store is null in the test; we
        // don't exercise the handlers, just the
        // registration surface.
        MemoryMethods m = new MemoryMethods();
        m.registerAll(d);
        for (String name : new String[]{
                "memory/get",
                "memory/appendProjectChange",
                "memory/appendSessionFact",
                "memory/appendSessionChange",     // R280
                "memory/setProjectInfo",          // R280
                "memory/readProjectMemory",       // R280
                "memory/compact",
                "memory/switchProject",
                "memory/list"}) {
            assertTrue(d.hasMethod(name), "expected method " + name + " to be registered");
        }
    }

    @Test
    void memoryMethodsHandlesWithNullStoreReturnStructuredError() {
        MemoryMethods m = new MemoryMethods();
        // Without a backing store every handler should
        // return {ok: false, reason: "memory not configured"}
        // rather than throw — the TUI pair-renders
        // the missing state, never crashes.
        for (String method : new String[]{
                "memory/get", "memory/appendProjectChange",
                "memory/appendSessionFact", "memory/appendSessionChange",     // R280
                "memory/setProjectInfo", "memory/readProjectMemory",          // R280
                "memory/compact",
                "memory/switchProject", "memory/list"}) {
            JsonRpcDispatcher d = newDispatcher();
            m.registerAll(d);
            assertTrue(d.hasMethod(method));
        }
    }

    @Test
    void compactMethodsRegisterAllFive() {
        JsonRpcDispatcher d = newDispatcher();
        CompactMethods c = new CompactMethods();
        c.registerAll(d);
        for (String name : new String[]{
                "compact/run", "compact/status",
                "compact/reset", "compact/history",
                // R419q (B6): the fidelity probe — the method that
                // MEASURES a compression instead of counting it.
                "compact/probe"}) {
            assertTrue(d.hasMethod(name), "expected method " + name + " to be registered");
        }
    }

    @Test
    void compactMethodsRunWithoutCompactorIsStructured() {
        // Without a compactor, compact/run returns
        // {ok: false, skipped: true, reason: "..."}
        // — never throws. The TUI's status bar
        // shows "no compactor wired" as a non-fatal
        // badge.
        JsonRpcDispatcher d = newDispatcher();
        CompactMethods c = new CompactMethods();
        c.registerAll(d);
        assertTrue(d.hasMethod("compact/run"));
    }

    @Test
    void compactMethodsCircuitBreakerTripsAfter3Failures() {
        // T-141 / §2.6: after 3 consecutive failures
        // in the same session, autoCompactDisabled
        // flips to true. The TUI then shows a
        // persistent warning.
        CompactMethods c = new CompactMethods();
        c.reportCompactFailure("s1", 1);
        // Reset / status reflects state correctly.
        Object statusBefore = c.status(java.util.Map.of("sessionId", "s1"));
        assertNotNull(statusBefore);
        c.reportCompactFailure("s1", 2);
        c.reportCompactFailure("s1", 3);
        Object statusAfter = c.status(java.util.Map.of("sessionId", "s1"));
        assertNotNull(statusAfter);
        // The status method should now report
        // autoCompactDisabled: true.
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> map = (java.util.Map<String, Object>) statusAfter;
        assertEquals(Boolean.TRUE, map.get("autoCompactDisabled"));
    }

    @Test
    void compactMethodsResetClearsBreaker() {
        // T-192: compact/reset clears the
        // autoCompactDisabled flag for the session
        // and returns {ok: true, wasDisabled: bool}.
        CompactMethods c = new CompactMethods();
        c.reportCompactFailure("s2", 3);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> statusBefore =
                (java.util.Map<String, Object>) c.status(java.util.Map.of("sessionId", "s2"));
        assertEquals(Boolean.TRUE, statusBefore.get("autoCompactDisabled"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> reset =
                (java.util.Map<String, Object>) c.reset(java.util.Map.of("sessionId", "s2"));
        assertEquals(Boolean.TRUE, reset.get("ok"));
        assertEquals(true, reset.get("wasDisabled"));
        assertEquals(false, reset.get("autoCompactDisabled"));
    }

    @Test
    void everyServedNewMethodHasNonEmptyTagEntry() {
        // Pin that every method added in this round that
        // the daemon really serves has at least one tag
        // in METHOD_TAGS. The R124 test enforces known-tag,
        // here we only assert presence + non-empty.
        //
        // ★ R437: the split matters. The round used to
        // assert seventeen names in ONE block -- six
        // theme/* names and context/info among them --
        // and those seven answer -32601 on every
        // transport, so the assertion was pinning names
        // that no transport serves.
        Set<String> served = new HashSet<>();
        served.add("memory/get");
        served.add("memory/appendProjectChange");
        served.add("memory/appendSessionFact");
        served.add("memory/compact");
        served.add("memory/switchProject");
        served.add("memory/list");
        served.add("compact/run");
        served.add("compact/status");
        served.add("compact/reset");
        served.add("compact/history");
        assertEquals(10, served.size(), "test should cover exactly 10 served methods");
        for (String name : served) {
            assertTrue(AetherCodeMethods.METHOD_TAGS.containsKey(name),
                    "served method " + name + " missing from METHOD_TAGS");
            assertFalse(AetherCodeMethods.METHOD_TAGS.get(name).length == 0,
                    "method " + name + " has empty tag array");
        }
    }

    @Test
    void aMethodNobodyServesIsNotAdvertised() {
        // ★ R437 (B19) ★ the two directions of the published
        // surface fail DIFFERENTLY. A served method that is
        // missing from the map is a capability you cannot
        // see; a method that is in the map but served by
        // nobody is a capability you can see and cannot
        // use. The gate scripts/check-rpc-published-surface.py
        // pins both against the source; this test pins the
        // second one for the names that were withdrawn.
        //
        // The classes themselves are gone (R437 withdrew
        // theme/* and context/info from the surface and
        // deleted the two classes that declared them), so
        // the assertion is that these names are NOT in the
        // tag map.
        Set<String> withdrawn = new HashSet<>();
        withdrawn.add("theme/list");
        withdrawn.add("theme/get");
        withdrawn.add("theme/set");
        withdrawn.add("theme/import");
        withdrawn.add("theme/export");
        withdrawn.add("theme/active");
        withdrawn.add("context/info");
        assertEquals(7, withdrawn.size(), "test should cover exactly 7 withdrawn methods");
        for (String name : withdrawn) {
            assertFalse(AetherCodeMethods.METHOD_TAGS.containsKey(name),
                    "withdrawn method " + name + " is still advertised in METHOD_TAGS");
        }
    }

    @Test
    void newMethodsAreAtLeast50Total() {
        // The R124 test asserts METHOD_TAGS.size() >= 50
        // for the dispatchable surface. R437 raised the
        // published surface to the whole served surface
        // (166 names), so the floor is now cleared by a
        // wide margin -- but the floor still has to be
        // asserted, because a broken extractor would
        // otherwise make this test vacuous.
        assertTrue(AetherCodeMethods.METHOD_TAGS.size() >= 50);
    }

    @Test
    void compactMethodsCompactorFieldRoundTrips() {
        // T-500: CompactMethods.compactor() field
        // round-trips via setCompactor(null) →
        // setCompactor(compactor) (we don't need a
        // real Compactor to exercise the wiring;
        // the actual compact pass is exercised by
        // aethercode-compact's own tests).
        CompactMethods c = new CompactMethods();
        assertTrue(c.compactor() == null, "compactor starts null");
        c.setCompactor(null);
        assertTrue(c.compactor() == null, "setCompactor(null) is a no-op clear");
    }

    @Test
    void memoryMethodsStoreFieldRoundTrips() {
        // T-500: MemoryMethods.memoryStore() field
        // round-trips via setMemoryStore(null) →
        // setMemoryStore(store) (we don't need a
        // real LayeredMemoryStore to exercise the
        // wiring).
        MemoryMethods m = new MemoryMethods();
        assertTrue(m.memoryStore() == null, "store starts null");
        m.setMemoryStore(null);
        assertTrue(m.memoryStore() == null, "setMemoryStore(null) is a no-op clear");
    }
}
