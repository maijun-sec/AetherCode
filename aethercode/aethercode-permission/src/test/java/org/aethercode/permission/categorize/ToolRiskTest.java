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

package org.aethercode.permission.categorize;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R470 / B48: the ask path's risk level has ONE owner
 * ({@link ToolRisk}), and the vocabulary it is expressed in
 * ({@link Risk}) is ONE list.
 *
 * <p>The first eleven cases moved here from the protocol module
 * ({@code JsonRpcPermissionPrompterTest}), where the level used to be
 * computed inline -- two modules, two vocabularies.
 */
class ToolRiskTest {

    // ---- the moved cases -------------------------------------------

    @Test
    void bashRmRfIsCritical() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", "rm -rf /tmp/foo");
        assertEquals(Risk.CRITICAL, ToolRisk.level("bash", input));
    }

    @Test
    void bashSudoIsCritical() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", "sudo apt install foo");
        assertEquals(Risk.CRITICAL, ToolRisk.level("bash", input));
    }

    @Test
    void bashMkfsIsCritical() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", "mkfs.ext4 /dev/sda");
        assertEquals(Risk.CRITICAL, ToolRisk.level("bash", input));
    }

    @Test
    void bashLsIsHigh() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", "ls -la");
        assertEquals(Risk.HIGH, ToolRisk.level("bash", input));
    }

    @Test
    void bashShellIsHigh() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", "echo hi");
        assertEquals(Risk.HIGH, ToolRisk.level("shell", input));
    }

    @Test
    void fileReadIsLow() {
        assertEquals(Risk.LOW, ToolRisk.level("file_read", new HashMap<>()));
    }

    @Test
    void fileWriteIsMedium() {
        assertEquals(Risk.MEDIUM, ToolRisk.level("file_write", new HashMap<>()));
    }

    @Test
    void fileDeleteIsHigh() {
        assertEquals(Risk.HIGH, ToolRisk.level("file_delete", new HashMap<>()));
    }

    @Test
    void unknownIsMedium() {
        assertEquals(Risk.MEDIUM, ToolRisk.level("some_random_tool", new HashMap<>()));
    }

    @Test
    void nullIsMedium() {
        assertEquals(Risk.MEDIUM, ToolRisk.level(null, new HashMap<>()));
    }

    @Test
    void bashDangerousForkBombIsCritical() {
        Map<String, Object> input = new HashMap<>();
        input.put("command", ":(){:|:&};:");
        assertEquals(Risk.CRITICAL, ToolRisk.level("bash", input));
    }

    // ---- the vocabulary --------------------------------------------

    /**
     * R470: the level the ask path produces is one of the levels the
     * SHARED enum knows -- the desktop and the TUI both declare a
     * four-value union, and {@code Risk.fromWire("critical")} used to
     * throw while the daemon itself produced "critical".
     */
    @Test
    void everyProducedLevelIsInTheSharedVocabulary() {
        for (Risk r : Risk.values()) {
            assertEquals(r, Risk.fromWire(r.wire()),
                    "the wire form of " + r + " must parse back");
        }
        assertEquals(Risk.CRITICAL, Risk.fromWire("critical"));
    }

    /**
     * R470: the ask path's level is never LOWER than the rule table's
     * severity for the same call.  The two are different quantities --
     * the ask path's level decides what the user sees, the table's
     * severity drives the consent policy -- but they are ORDERED, and
     * the order is what makes "unify them" a decision about WHICH one
     * wins rather than a refactor.
     */
    @Test
    void theAskLevelIsNeverLowerThanTheRuleTablesSeverity() {
        // a LIST, not a map: the same tool name appears more than once
        // with different arguments, and a map would keep only the last.
        record Case(String tool, Map<String, Object> args) {}
        java.util.List<Case> calls = java.util.List.of(
                new Case("bash", Map.of("command", "ls -la")),
                new Case("bash", Map.of("command", "rm -rf /tmp/foo")),
                new Case("bash", Map.of("command", "curl https://example.com")),
                new Case("file_read", Map.of()),
                new Case("file_write", Map.of()),
                new Case("file_delete", Map.of()),
                new Case("some_unknown_tool", Map.of()));

        RiskCategorizer table = new RiskCategorizer();
        for (Case c : calls) {
            Risk ask = ToolRisk.level(c.tool(), c.args());
            Risk tableRisk = table.categorize(new ToolCall(c.tool(), c.args())).risk();
            assertTrue(ask.severity() >= tableRisk.severity(),
                    "the ask level (" + ask + ") must not be lower than the rule table's ("
                            + tableRisk + ") for " + c.tool() + " " + c.args());
        }
    }
}
