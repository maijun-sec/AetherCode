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

package org.aethercode.permission.preset;

import org.aethercode.permission.Rule;
import org.aethercode.permission.policy.PermissionDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R459: the preset catalogue, and the document that holds the preset
 * BESIDE the user's own rules.
 *
 * <p>The first two cases are the ones that matter most: before R459 the
 * two writers of the policy document each dropped the other one's key,
 * so choosing a preset ERASED every "always allow" rule the user had,
 * and adding an "always allow" rule ERASED the chosen preset.
 */
class PermissionPresetsR459Test {

    // --- the document: two halves, two writers, neither destroys the other

    @Test
    @DisplayName("R459: writing the preset KEEPS the user's rules")
    void writingThePresetKeepsTheUsersRules(@TempDir Path tmp) throws Exception {
        Path doc = tmp.resolve("permissions.json");
        PermissionDocument.write(doc,
                List.of(new Rule("git", null, "the user's own rule")), null);

        PermissionDocument.writePreset(doc, "strict");

        PermissionDocument.Document after = PermissionDocument.read(doc);
        assertEquals(1, after.rules().size(),
                "the rules must survive a preset write");
        assertEquals("git", after.rules().get(0).tool());
        assertEquals("the user's own rule", after.rules().get(0).reason());
        assertEquals("strict", after.preset());
    }

    @Test
    @DisplayName("R459: writing a rule KEEPS the chosen preset")
    void writingARuleKeepsTheChosenPreset(@TempDir Path tmp) throws Exception {
        Path doc = tmp.resolve("permissions.json");
        PermissionDocument.writePreset(doc, "cautious");

        PermissionDocument.writeRules(doc, List.of(new Rule("bash", null, "mine")));

        PermissionDocument.Document after = PermissionDocument.read(doc);
        assertEquals("cautious", after.preset(),
                "the preset must survive a rule write");
        assertEquals(1, after.rules().size());
        assertEquals("bash", after.rules().get(0).tool());
    }

    @Test
    @DisplayName("R459: a missing document reads as empty, not as a crash")
    void aMissingDocumentReadsAsEmpty(@TempDir Path tmp) {
        PermissionDocument.Document d = PermissionDocument.read(tmp.resolve("nope.json"));
        assertTrue(d.rules().isEmpty());
        assertNull(d.preset());
    }

    @Test
    @DisplayName("R459: a malformed document reads as empty")
    void aMalformedDocumentReadsAsEmpty(@TempDir Path tmp) throws Exception {
        Path doc = tmp.resolve("permissions.json");
        Files.writeString(doc, "{ this is not json");
        PermissionDocument.Document d = PermissionDocument.read(doc);
        assertTrue(d.rules().isEmpty());
        assertNull(d.preset());
    }

    // --- the catalogue

    @Test
    @DisplayName("R459: the catalogue carries the three ids the wire accepts")
    void theCatalogueCarriesTheThreeIds() {
        assertEquals(List.of("permissive", "cautious", "strict"), PermissionPresets.ids());
        assertNotNull(PermissionPresets.byId("strict").orElse(null));
        assertTrue(PermissionPresets.byId("nonsense").isEmpty());
    }

    @Test
    @DisplayName("R459: the presets are DIFFERENT from each other")
    void thePresetsAreDifferentFromEachOther() {
        // permissive allows the read-only tools, cautious does not, and
        // strict denies. Two presets with the same rules would be two
        // names for one thing, and the client could not tell which one
        // the user picked.
        List<String> permissive = toolNames(PermissionPresets.rulesFor("permissive"));
        List<String> cautious = toolNames(PermissionPresets.rulesFor("cautious"));
        List<String> strict = toolNames(PermissionPresets.rulesFor("strict"));
        assertFalse(permissive.equals(cautious), "permissive and cautious are the same preset");
        assertFalse(cautious.equals(strict), "cautious and strict are the same preset");
        assertTrue(permissive.contains("file_read"));
        assertTrue(permissive.contains("glob"));
        assertTrue(permissive.contains("grep"));
        assertTrue(cautious.contains("file_read"));
        assertFalse(cautious.contains("grep"),
                "cautious is the one that does not auto-allow the search tool");
        assertTrue(strict.contains("bash"));
        assertTrue(strict.contains("file_write"));
    }

    @Test
    @DisplayName("R459: every preset rule is marked, so switching presets can take the old one away")
    void everyPresetRuleIsMarked() {
        for (String id : PermissionPresets.ids()) {
            for (Rule r : PermissionPresets.rulesFor(id)) {
                assertTrue(PermissionPresets.isPresetRule(r),
                        "a preset rule must carry the marker: " + r);
                assertTrue(r.reason().contains(id));
            }
        }
        assertFalse(PermissionPresets.isPresetRule(new Rule("git", null, "the user's own rule")),
                "the user's own rule must NOT be marked");
    }

    @Test
    @DisplayName("R459: the decision of a rule is read from the catalogue, not from the reason")
    void theDecisionComesFromTheCatalogue() {
        for (String id : PermissionPresets.ids()) {
            for (Rule r : PermissionPresets.rulesFor(id)) {
                String decision = PermissionPresets.decisionOf(r);
                assertTrue("allow".equals(decision) || "deny".equals(decision),
                        "a preset rule must resolve to a decision: " + r);
                boolean catalogued = PermissionPresets.byId(id).orElseThrow().rules().stream()
                        .anyMatch(spec -> spec.tool().equals(r.tool())
                                && spec.decision().equals(decision));
                assertTrue(catalogued,
                        "the decision must be the catalogue's: " + r + " -> " + decision);
            }
        }
    }

    private static List<String> toolNames(List<Rule> rules) {
        return rules.stream().map(Rule::tool).toList();
    }
}
