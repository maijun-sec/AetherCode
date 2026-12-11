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

package org.aethercode.hooks.builtin;

import org.aethercode.core.tool.WriteMode;
import org.aethercode.hooks.Hook;
import org.aethercode.hooks.Hook.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R505: THE WRITE GUARD SPEAKS THE TOOL'S VOCABULARY.
 *
 * <p>The peer re-read the hook article and found that the built-in
 * write-guard edits the tool arguments in place: it removed the
 * {@code overwrite} key from the very map the permission gate evaluates
 * afterwards and the audit trail serialises.  Reading that further turned
 * up the sharper half -- the key it removed was never the tool's key.
 *
 * <p>{@code file_write} has read {@code mode} (with the values
 * {@code overwrite} / {@code append}) since R720; {@code overwrite} was a
 * boolean the tool's schema never declared.  So the guard's refusal
 * message taught the model a parameter the tool did not read, and the one
 * message served both intents -- an append was told to overwrite.
 *
 * <p>⇒ These cases pin the new contract:
 * <ul>
 *   <li>the tool's own key unlocks the guard,</li>
 *   <li>the legacy key does not,</li>
 *   <li>the guard does not edit the caller's map,</li>
 *   <li>an append is never offered the destructive answer.</li>
 * </ul>
 */
class WriteExistingFileGuardHookR505Test {

    @TempDir
    Path projectRoot;

    private WriteExistingFileGuardHook hook;

    @BeforeEach
    void setUp() {
        hook = new WriteExistingFileGuardHook(projectRoot);
    }

    private Map<String, Object> write(Path target, String mode) {
        Map<String, Object> input = new HashMap<>();
        input.put("file_path", target.toString());
        input.put("content", "x");
        if (mode != null) input.put(WriteMode.KEY, mode);
        return input;
    }

    private Outcome run(Map<String, Object> input) throws Exception {
        return hook.run(Hook.HookContext.forPre("s1", "file_write", input)).get();
    }

    @Test
    void theToolsOwnKeyUnlocksTheGuard() throws Exception {
        Path existing = projectRoot.resolve("existing.txt");
        Files.writeString(existing, "hello");
        Outcome o = run(write(existing, WriteMode.OVERWRITE));
        assertThat(o).isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void theLegacyKeyNoLongerUnlocksTheGuard() throws Exception {
        Path existing = projectRoot.resolve("existing.txt");
        Files.writeString(existing, "hello");
        Map<String, Object> input = write(existing, null);
        input.put("overwrite", true);
        Outcome o = run(input);
        assertThat(o).as("the tool never read `overwrite`, so the guard must not either")
                .isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) o).reason())
                .contains("mode=\"overwrite\"")
                .doesNotContain("overwrite: true");
        assertThat(input).as("the map the caller owns is still the caller's")
                .containsKey("overwrite");
    }

    @Test
    void theGuardDoesNotEditTheCallersMap() throws Exception {
        Path existing = projectRoot.resolve("existing.txt");
        Files.writeString(existing, "hello");
        Map<String, Object> input = write(existing, WriteMode.OVERWRITE);
        input.put("overwrite", true);
        Map<String, Object> before = new HashMap<>(input);
        run(input);
        assertThat(input).as("the permission gate and the audit trail read this map "
                + "AFTER the hooks ran")
                .isEqualTo(before);
    }

    @Test
    void anAppendIsNotOfferedTheDestructiveAnswer() throws Exception {
        Path existing = projectRoot.resolve("existing.txt");
        Files.writeString(existing, "hello");
        Outcome o = run(write(existing, WriteMode.APPEND));
        assertThat(o).isInstanceOf(Hook.Outcome.Block.class);
        assertThat(((Hook.Outcome.Block) o).reason())
                .contains("file_read")
                .doesNotContain("overwrite");
    }

    @Test
    void anAppendAfterAReadIsAllowed() throws Exception {
        Path existing = projectRoot.resolve("existing.txt");
        Files.writeString(existing, "hello");
        Map<String, Object> read = new HashMap<>();
        read.put("file_path", existing.toString());
        assertThat(hook.run(Hook.HookContext.forPre("s1", "file_read", read)).get())
                .isInstanceOf(Hook.Outcome.Continue.class);
        Outcome o = run(write(existing, WriteMode.APPEND));
        assertThat(o).isInstanceOf(Hook.Outcome.Continue.class);
    }

    @Test
    void theIntentIsReadTheWayTheToolReadsIt() {
        Map<String, Object> none = new HashMap<>();
        assertThat(WriteMode.intent(none))
                .as("the tool's default is to truncate, and nobody acknowledged it")
                .isEqualTo(WriteMode.Intent.UNACKNOWLEDGED_OVERWRITE);
        Map<String, Object> overwrite = new HashMap<>();
        overwrite.put(WriteMode.KEY, WriteMode.OVERWRITE);
        assertThat(WriteMode.intent(overwrite))
                .isEqualTo(WriteMode.Intent.ACKNOWLEDGED_OVERWRITE);
        Map<String, Object> append = new HashMap<>();
        append.put(WriteMode.KEY, WriteMode.APPEND);
        assertThat(WriteMode.intent(append)).isEqualTo(WriteMode.Intent.APPEND);
        assertThat(WriteMode.intent(null))
                .isEqualTo(WriteMode.Intent.UNACKNOWLEDGED_OVERWRITE);
    }
}
