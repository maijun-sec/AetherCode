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

package org.aethercode.tasks.phase12;

import org.aethercode.tasks.rpc.GrantHandlers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 1.2 (T-1-18 / design.md §3.1): 4 handler tests for
 * the {@code grants/*} methods. The tests use a stub
 * permission adapter (a real PermissionMethods would pull
 * in aethercode-protocol at compile time, which would
 * cycle the reactor). The wire shape is the same — the
 * adapter is a stand-in for the production
 * {@code permission/list | permission/revoke | permission/clear}
 * trio.
 */
class GrantMethodsT118Test {

    @TempDir Path tmp;
    private List<Map<String, Object>> stubGrants;
    private AtomicInteger stubRevokeCount;
    private AtomicInteger stubClearCount;
    private List<String> appliedPresets;
    private GrantHandlers handlers;

    @BeforeEach
    void setUp() {
        stubGrants = new ArrayList<>();
        stubGrants.add(grant("g-1", "user", "bash", "ALLOW"));
        stubGrants.add(grant("g-2", "user", "file.read", "ALLOW"));
        stubRevokeCount = new AtomicInteger();
        stubClearCount = new AtomicInteger();
        appliedPresets = new ArrayList<>();
        handlers = new GrantHandlers(
                p -> {
                    // Apply the optional category filter.
                    Object cat = p.get("category");
                    if (cat == null) return new ArrayList<>(stubGrants);
                    List<Map<String, Object>> out = new ArrayList<>();
                    for (Map<String, Object> g : stubGrants) {
                        if (cat.equals(g.get("category"))) out.add(g);
                    }
                    return out;
                },
                (scope, sessionId) -> {
                    stubClearCount.incrementAndGet();
                    int n = stubGrants.size();
                    stubGrants.clear();
                    return n;
                },
                p -> {
                    stubRevokeCount.incrementAndGet();
                    String id = (String) p.get("id");
                    stubGrants.removeIf(g -> id.equals(g.get("id")));
                },
                // R459: the preset side arrives as callbacks -- the
                // catalogue, the preset on record, and the applier.
                // The handler itself writes no file: it used to, and
                // that write is what erased the user's rules.
                new GrantHandlers.PresetSource() {
                    @Override public List<Map<String, Object>> catalogue() {
                        return List.of(
                                Map.of("id", "permissive", "summary", "p", "rules", List.of()),
                                Map.of("id", "cautious", "summary", "c", "rules", List.of()),
                                Map.of("id", "strict", "summary", "s", "rules", List.of()));
                    }
                    @Override public String active() { return "cautious"; }
                    @Override public Map<String, Object> apply(String presetId) {
                        appliedPresets.add(presetId);
                        Map<String, Object> out = new LinkedHashMap<>();
                        out.put("ok", Boolean.TRUE);
                        out.put("preset", presetId);
                        out.put("applied", 4);
                        return out;
                    }
                });
    }

    private static Map<String, Object> grant(String id, String scope, String cat, String decision) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("id", id);
        g.put("scope", scope);
        g.put("category", cat);
        g.put("decision", decision);
        return g;
    }

    @Test
    void grantsListReturnsAllByDefault() {
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) handlers.list(Map.of());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("grants");
        assertNotNull(rows);
        assertEquals(2, rows.size());
    }

    @Test
    void grantsListFiltersByCategory() {
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) handlers.list(
                Map.of("category", "bash"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("grants");
        assertEquals(1, rows.size());
        assertEquals("g-1", rows.get(0).get("id"));
    }

    @Test
    void grantsRevokeReturnsOkAndInvokesAdapter() {
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) handlers.revoke(
                Map.of("id", "g-1"));
        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals("g-1", r.get("id"));
        assertEquals(1, stubRevokeCount.get());
    }

    @Test
    void grantsListPublishesThePresetCatalogueAndThePresetOnRecord() {
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) handlers.list(Map.of());
        assertEquals("cautious", r.get("activePreset"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("presets");
        assertNotNull(rows);
        assertEquals(3, rows.size());
        assertEquals("permissive", rows.get(0).get("id"));
    }

    @Test
    void grantsSetPresetDelegatesToTheApplier() {
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) handlers.setPreset(
                Map.of("preset", "strict"));
        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals("strict", r.get("preset"));
        assertEquals(List.of("strict"), appliedPresets);
    }

    @Test
    void grantsSetPresetRejectsAPresetTheCatalogueDoesNotCarry() {
        // The catalogue is the DAEMON's: a client can only produce an
        // id the daemon published, so the check is against it rather
        // than against a second list of names written here.
        assertThrows(IllegalArgumentException.class, () -> handlers.setPreset(
                Map.of("preset", "nonsense")));
        assertTrue(appliedPresets.isEmpty(),
                "a rejected preset must not reach the applier");
    }
}
