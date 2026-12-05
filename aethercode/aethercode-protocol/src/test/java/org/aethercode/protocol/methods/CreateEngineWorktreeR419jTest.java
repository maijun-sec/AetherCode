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

import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionManager;
import org.aethercode.sdk.SessionSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419j (A7) — {@code createEngine} must RESOLVE the worktree name.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The desktop sends the worktree <b>name</b> it got back from
 * {@code listWorktrees}, not a path. The name used to travel into the
 * {@link SessionSpec} as {@code worktree} — and was then dropped by
 * the engine factory (an empty branch), so the session ran in the
 * daemon's cwd.
 *
 * <p>The name can only be turned into a directory by whoever owns the
 * {@link org.aethercode.sdk.WorktreeManager} — the protocol layer. So
 * the resolution happens HERE, and what reaches the factory is a
 * <b>cwd</b>.
 */
class CreateEngineWorktreeR419jTest {

    @TempDir Path root;
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }


    private AetherCodeEngine engineFor(String sessionId) {
        return new AetherCodeEngine.Builder()
                .cwd(root)
                .sessionId(sessionId)
                .apiKey("test-key-not-a-real-one")
                .build();
    }

    @Test
    void theWorktreeNameIsResolvedIntoACwd() {
        AtomicReference<SessionSpec> seen = new AtomicReference<>();
        SessionManager sm = new SessionManager(id -> engineFor(id));
        sm.setEngineFactoryWithSpec(spec -> {
            seen.set(spec);
            return engineFor(spec.sessionId());
        });
        AetherCodeMethods methods = new AetherCodeMethods(
                engineFor("base"), sm, n -> { });

        String wtName = "r419j-wt-" + System.nanoTime();
        Map<String, Object> r = asMap(methods.createEngine(
                Map.of("sessionId", "s-wt", "worktree", wtName)));

        assertThat(r).as("createEngine must succeed").containsEntry("ok", true);
        assertThat(seen.get()).as("the factory must be called with a spec").isNotNull();
        assertThat(seen.get().cwd())
                .as("the worktree NAME must have been resolved into a real cwd")
                .isNotNull()
                .contains(wtName);
        assertThat(seen.get().worktree())
                .as("the resolved worktree travels as a cwd — the raw name must not survive")
                .isNull();
    }

    @Test
    void aPlainCwdIsPassedThroughUnchanged() {
        AtomicReference<SessionSpec> seen = new AtomicReference<>();
        SessionManager sm = new SessionManager(id -> engineFor(id));
        sm.setEngineFactoryWithSpec(spec -> {
            seen.set(spec);
            return engineFor(spec.sessionId());
        });
        AetherCodeMethods methods = new AetherCodeMethods(
                engineFor("base"), sm, n -> { });

        Map<String, Object> r = asMap(methods.createEngine(
                Map.of("sessionId", "s-cwd", "cwd", root.toString())));

        assertThat(r).as("createEngine must succeed").containsEntry("ok", true);
        assertThat(seen.get().cwd()).isEqualTo(root.toString());
        assertThat(seen.get().worktree()).isNull();
    }

    @Test
    void cwdAndWorktreeAreStillMutuallyExclusive() {
        SessionManager sm = new SessionManager(id -> engineFor(id));
        AetherCodeMethods methods = new AetherCodeMethods(
                engineFor("base"), sm, n -> { });

        Map<String, Object> r = asMap(methods.createEngine(Map.of(
                "sessionId", "s-both", "cwd", root.toString(), "worktree", "wt")));

        assertThat(r).as("the contract is unchanged — the two are exclusive")
                .containsEntry("ok", false);
    }
}
