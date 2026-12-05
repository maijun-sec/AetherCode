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

package org.aethercode.hooks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419g — the {@code hooks} block of {@code settings.json} may
 * configure the CHAIN, not only the rules.
 *
 * <p>Two things are pinned here:
 * <ul>
 *   <li>{@code timeoutMs} and {@code failClosed} are read out of
 *       the same block the rule lists live in;</li>
 *   <li>a {@code log} action whose target is a BARE FILE NAME
 *       does not throw. It used to: {@code getParent()} of
 *       {@code "audit.log"} is null, {@code createDirectories(null)}
 *       throws NPE — and now that the chain fails CLOSED, a NPE
 *       in the hook that only OBSERVES would refuse the tool
 *       call. The log target must never be able to block the
 *       action it is watching.</li>
 * </ul>
 */
class SettingsHooksR419gTest {

    private static Hook.HookContext preCtx() {
        return Hook.HookContext.forPre("s1", "bash", Map.of("command", "ls"));
    }

    @Test
    void theHooksBlockConfiguresTheDeadlineAndTheFailClosedSwitch() {
        HookRegistry r = SettingsHooks.loadFromMap(Map.of(
                "hooks", Map.of(
                        "timeoutMs", 1234,
                        "failClosed", false)), new HookRegistry());

        assertThat(r.timeoutMs()).isEqualTo(1234L);
        assertThat(r.failClosed()).isFalse();
    }

    @Test
    void theChainSettingsSurviveTheFileRouteToo(@TempDir Path tmp) throws Exception {
        Path settings = tmp.resolve("settings.json");
        Files.writeString(settings, """
                {"hooks": {"timeoutMs": 250, "failClosed": true}}
                """);

        HookRegistry r = SettingsHooks.loadFrom(settings, new HookRegistry());

        assertThat(r.timeoutMs()).isEqualTo(250L);
        assertThat(r.failClosed()).isTrue();
    }

    @Test
    void aDenyRuleFromSettingsBlocksTheCall() {
        HookRegistry r = SettingsHooks.loadFromMap(Map.of(
                "hooks", Map.of(
                        "PreToolUse", List.of(Map.of(
                                "matcher", "bash",
                                "action", "deny",
                                "reason", "no shell from this project")))), new HookRegistry());

        Hook.Outcome o = r.runAll(Hook.Kind.PRE_TOOL_USE, preCtx()).join();

        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) o).reason()).isEqualTo("no shell from this project");
    }

    @Test
    void aLogActionWithABareFileNameDoesNotThrow(@TempDir Path tmp) {
        // "audit.log" — no parent directory.
        HookRegistry r = SettingsHooks.loadFromMap(Map.of(
                "hooks", Map.of(
                        "PostToolUse", List.of(Map.of(
                                "matcher", "*",
                                "action", "log",
                                "path", "audit.log")))), new HookRegistry());

        Hook.Outcome o = r.runAll(Hook.Kind.POST_TOOL_USE,
                Hook.HookContext.forPost("s1", "bash", Map.of(),
                        org.aethercode.core.tool.Tool.ToolResult.of("done"))).join();

        assertThat(o)
                .as("a logging hook that cannot write must not refuse anything")
                .isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void aLogActionWithAParentDirectoryStillWrites(@TempDir Path tmp) {
        Path target = tmp.resolve("nested").resolve("audit.log");
        HookRegistry r = SettingsHooks.loadFromMap(Map.of(
                "hooks", Map.of(
                        "PostToolUse", List.of(Map.of(
                                "matcher", "*",
                                "action", "log",
                                "path", target.toString())))), new HookRegistry());

        r.runAll(Hook.Kind.POST_TOOL_USE,
                Hook.HookContext.forPost("s1", "bash", Map.of(),
                        org.aethercode.core.tool.Tool.ToolResult.of("done"))).join();

        assertThat(Files.exists(target)).isTrue();
    }
}
