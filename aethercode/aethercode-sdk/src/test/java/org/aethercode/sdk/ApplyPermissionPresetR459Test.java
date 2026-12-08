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

package org.aethercode.sdk;

import org.aethercode.permission.ProjectPermissionPolicy;
import org.aethercode.permission.Rule;
import org.aethercode.permission.policy.PermissionDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R459: applying a permission preset.
 *
 * <p>Before R459 {@code grants/setPreset} wrote the whole policy
 * document with one {@code Files.writeString}: choosing a preset
 * ERASED every "always allow" rule the user had, and nothing ever
 * read the preset back, so the preset had no effect at all. These
 * cases pin the two halves of the fix: the document keeps both of its
 * facts, and the preset reaches the LIVE policy.
 */
class ApplyPermissionPresetR459Test {

    @Test
    @DisplayName("R459: applying a preset installs it AND keeps the user's own rules")
    void applyingAPresetInstallsItAndKeepsTheUsersRules(@TempDir Path tmp) throws Exception {
        Path home = tmp.resolve("home");
        Path doc = home.resolve(".aethercode").resolve("permissions.json");
        Files.createDirectories(doc.getParent());
        Files.writeString(doc,
                "{\"version\":1,\"rules\":[{\"tool\":\"git\",\"prompt\":null,\"reason\":\"mine\"}]}");

        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            AetherCodeEngine engine = AetherCodeEngine.builder().cwd(tmp).build();

            Map<String, Object> answer = engine.applyPermissionPreset("strict");

            assertEquals(Boolean.TRUE, answer.get("ok"));
            assertEquals("strict", answer.get("preset"));

            // 1. the document kept BOTH halves
            PermissionDocument.Document after = PermissionDocument.read(doc);
            assertEquals(1, after.rules().size(),
                    "the user's own rule must survive a preset write");
            assertEquals("git", after.rules().get(0).tool());
            assertEquals("strict", after.preset());

            // 2. the live policy carries the user's rule AND the preset's
            ProjectPermissionPolicy ppp = (ProjectPermissionPolicy) engine.policy();
            assertTrue(hasRule(ppp.rules().allow, "git", "mine"),
                    "the user's own rule must still be in force");
            assertTrue(hasRule(ppp.rules().deny, "bash", null),
                    "the preset's deny rule must be in force");
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    @Test
    @DisplayName("R459: switching presets takes the old preset's rules away")
    void switchingPresetsTakesTheOldRulesAway(@TempDir Path tmp) {
        Path home = tmp.resolve("home");
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            AetherCodeEngine engine = AetherCodeEngine.builder().cwd(tmp).build();
            engine.applyPermissionPreset("strict");
            engine.applyPermissionPreset("permissive");

            ProjectPermissionPolicy ppp = (ProjectPermissionPolicy) engine.policy();
            assertFalse(hasRule(ppp.rules().deny, "bash", null),
                    "the strict deny rule must be gone after switching presets");
            assertTrue(hasRule(ppp.rules().allow, "file_read", null),
                    "the permissive rule must be in force");
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    @Test
    @DisplayName("R459: an unknown preset is refused")
    void anUnknownPresetIsRefused(@TempDir Path tmp) {
        String oldHome = System.getProperty("user.home");
        System.setProperty("user.home", tmp.resolve("home").toString());
        try {
            AetherCodeEngine engine = AetherCodeEngine.builder().cwd(tmp).build();
            assertThrows(IllegalArgumentException.class,
                    () -> engine.applyPermissionPreset("nonsense"));
        } finally {
            System.setProperty("user.home", oldHome);
        }
    }

    private static boolean hasRule(List<Rule> rules, String tool, String reason) {
        for (Rule r : rules) {
            if (!tool.equals(r.tool())) continue;
            if (reason == null) return true;
            if (reason.equals(r.reason())) return true;
        }
        return false;
    }
}
