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

import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419j (A7) — the worktree the user picked must actually bind the
 * session.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The desktop's WorktreePanel promises "Next new session binds to
 * …" and the desktop really sends {@code createEngine({worktree:
 * "<name>"})}. That name reached {@code Main.buildEngineForSession} —
 * and was then <b>dropped by an EMPTY branch</b> whose own comment
 * called the integration "out of scope for R361". The session ran in
 * the daemon's cwd, and the promise on screen was a lie.
 *
 * <p>This test drives the factory the daemon, the {@code createEngine}
 * RPC, the REPL and {@code --print} all go through.
 */
class MainWorktreeR419jTest {

    private static Main mainFor(Path cwd) {
        Main main = new Main();
        main.cwd = cwd;
        // the scans are not what this test is about, and they
        // would touch the user's real home directory
        main.noSkills = true;
        main.noAgents = true;
        return main;
    }

    @Test
    void aWorktreePathBecomesTheSessionCwd(@TempDir Path root) throws Exception {
        Path wt = root.resolve("wt-a");
        Files.createDirectories(wt);

        AetherCodeEngine engine = mainFor(root).buildEngineForSession(
                new SessionSpec("s1", null, wt.toString(), null));

        assertThat(engine.appState().cwd())
                .as("the worktree must BE the session's cwd — not the daemon's")
                .isEqualTo(wt.toAbsolutePath().normalize());
    }

    @Test
    void withoutAWorktreeTheDaemonCwdStays(@TempDir Path root) throws Exception {
        AetherCodeEngine engine = mainFor(root).buildEngineForSession(
                SessionSpec.of("s2"));

        assertThat(engine.appState().cwd())
                .as("no worktree ⇒ the daemon's cwd")
                .isEqualTo(root.toAbsolutePath().normalize());
    }

    @Test
    void anExplicitCwdStillWins(@TempDir Path root) throws Exception {
        Path other = root.resolve("other");
        Files.createDirectories(other);

        AetherCodeEngine engine = mainFor(root).buildEngineForSession(
                new SessionSpec("s3", other.toString(), null, null));

        assertThat(engine.appState().cwd())
                .as("cwd and worktree are mutually exclusive; cwd must still work")
                .isEqualTo(other.toAbsolutePath().normalize());
    }

    @Test
    void aWorktreeThatIsNotADirectoryIsIgnored(@TempDir Path root) {
        AetherCodeEngine engine = mainFor(root).buildEngineForSession(
                new SessionSpec("s4", null, root.resolve("nope").toString(), null));

        assertThat(engine.appState().cwd())
                .as("a worktree path that does not exist must NOT silently become the cwd")
                .isEqualTo(root.toAbsolutePath().normalize());
    }
}
