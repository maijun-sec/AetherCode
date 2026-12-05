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

package org.aethercode.cli;

import org.aethercode.hooks.Hook;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419g — the {@code settings.json} hooks block must reach the
 * engine.
 *
 * <p>★ WHAT WAS BROKEN ★ {@code SettingsHooks} implemented the
 * documented {@code {"hooks": {"PreToolUse": [...]}}} format and
 * had **zero production construction sites**: nothing ever called
 * it, so a user who declared a hook got silence — the rule was
 * never registered on any engine and the tool call went through
 * anyway. The documented configuration surface was a fiction.
 *
 * <p>★ WHY THIS TEST CALLS THE REAL FACTORY ★ the wiring lives in
 * {@code Main.buildEngineForSession(SessionSpec)} — the one place
 * the daemon, the {@code createEngine} RPC, the REPL and
 * {@code --print} all go through. Asserting on the loader alone
 * would prove nothing about the daemon; this builds an engine the
 * way the daemon does and asks its registry what it would do.
 */
class MainSettingsHooksR419gTest {

    private static Main mainFor(Path cwd) {
        Main main = new Main();
        main.cwd = cwd;
        // the scans are not what this test is about, and they
        // would touch the user's real home directory
        main.noSkills = true;
        main.noAgents = true;
        return main;
    }

    private static void writeSettings(Path cwd, String json) throws Exception {
        Path settings = cwd.resolve(".aethercode").resolve("settings.json");
        Files.createDirectories(settings.getParent());
        Files.writeString(settings, json);
    }

    private static Hook.Outcome preFor(AetherCodeEngine engine, String tool) {
        return engine.hookRegistry().runAll(Hook.Kind.PRE_TOOL_USE,
                Hook.HookContext.forPre("s1", tool, Map.of("command", "ls"))).join();
    }

    @Test
    void theEngineCarriesTheProjectsSettingsHooks(@TempDir Path cwd) throws Exception {
        writeSettings(cwd, """
                {"hooks": {"PreToolUse": [
                  {"matcher": "bash", "action": "deny", "reason": "no shell from this project"}
                ]}}
                """);

        AetherCodeEngine engine = mainFor(cwd).buildEngineForSession(SessionSpec.of("s1"));

        Hook.Outcome denied = preFor(engine, "bash");
        assertThat(denied)
                .as("the project's deny rule must reach the engine")
                .isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) denied).reason())
                .isEqualTo("no shell from this project");

        Hook.Outcome allowed = preFor(engine, "file_read");
        assertThat(allowed)
                .as("a rule that matches one tool must not block the others")
                .isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void theChainSettingsReachTheEngineToo(@TempDir Path cwd) throws Exception {
        writeSettings(cwd, """
                {"hooks": {"timeoutMs": 1500, "failClosed": false}}
                """);

        AetherCodeEngine engine = mainFor(cwd).buildEngineForSession(SessionSpec.of("s1"));

        assertThat(engine.hookRegistry().timeoutMs()).isEqualTo(1500L);
        assertThat(engine.hookRegistry().failClosed()).isFalse();
    }

    @Test
    void aProjectWithoutASettingsFileStillGetsAnEngine(@TempDir Path cwd) {
        // no settings.json at all — the registry is still there
        // (with its defaults), so the built-in guards keep working.
        AetherCodeEngine engine = mainFor(cwd).buildEngineForSession(SessionSpec.of("s1"));

        assertThat(engine.hookRegistry()).isNotNull();
        assertThat(engine.hookRegistry().timeoutMs())
                .isEqualTo(org.aethercode.hooks.HookRegistry.DEFAULT_TIMEOUT_MS);
    }
}
