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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.aethercode.memory.MemoryLifecycle;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R430: the memory wiring must reach EVERY engine the CLI builds.
 *
 * <p>&#9670; THE GAP THIS PINS &#9670; the downstream's memory article
 * (§4.12) carries the row "the memory lifecycle is not installed on three
 * paths": the headless {@code --print} run, the headless
 * {@code --stream-json} run, and the engines the {@code createEngine} RPC
 * materialises for a new session.  Those engines recalled nothing, audited
 * nothing, decayed nothing and extracted nothing.
 *
 * <p>&#9670; WHY THE STORE IS SHARED AND THE LIFECYCLE IS NOT &#9670; the
 * store is the DATA (two stores over one database file are two truths that
 * drift), while the lifecycle carries per-session state (the active
 * session id, the working buffer) that two concurrent sessions must not
 * overwrite.
 *
 * <p>&#9670; WHY THE ENGINE IS BUILT THROUGH Main &#9670; the three paths
 * all go through {@code Main.buildEngineForSession}; a test that built its
 * own engine would be structurally incapable of failing.
 */
class MainMemoryLifecycleR430Test {

    @TempDir Path tmp;

    @BeforeEach
    void setUp() {
        // a test must not write into the user's real ~/.aethercode
        MemoryWiring.setMemoryBaseForTesting(tmp.resolve("mem"));
        MemoryWiring.clearForTesting();
    }

    @AfterEach
    void tearDown() {
        MemoryWiring.setMemoryBaseForTesting(null);
        MemoryWiring.clearForTesting();
    }

    @Test
    void everyEngineTheCliBuildsCarriesARealMemoryLifecycle() {
        AetherCodeEngine engine = new Main()
                .buildEngineForSession(SessionSpec.of("r430-session-a"));

        MemoryLifecycle lifecycle = engine.memoryLifecycle();
        assertNotNull(lifecycle,
                "the engine must carry a memory lifecycle");
        assertNotNull(lifecycle.store(),
                "★ the lifecycle must carry a REAL store ★ the engine's default is a "
                        + "disabled no-op with no store -- that is the shape of the gap "
                        + "this round closes");
        assertTrue(lifecycle.config().enabled(),
                "the installed lifecycle must be enabled (the default no-op is not)");
    }

    @Test
    void twoSessionsShareOneStoreButNotOneLifecycle() {
        Main main = new Main();
        AetherCodeEngine a = main.buildEngineForSession(SessionSpec.of("r430-a"));
        AetherCodeEngine b = main.buildEngineForSession(SessionSpec.of("r430-b"));

        assertSame(a.memoryLifecycle().store(), b.memoryLifecycle().store(),
                "★ ONE store per memory base ★ two stores over one database file are "
                        + "two truths that drift");
        assertNotSame(a.memoryLifecycle(), b.memoryLifecycle(),
                "★ ONE lifecycle per engine ★ the lifecycle carries per-session state "
                        + "(the active session id, the working buffer) that two "
                        + "concurrent sessions must not overwrite");
    }

    @Test
    void installingTwiceKeepsTheSameLifecycle() {
        AetherCodeEngine engine = new Main()
                .buildEngineForSession(SessionSpec.of("r430-twice"));

        MemoryLifecycle first = engine.memoryLifecycle();
        MemoryLifecycle again = MemoryWiring.installOn(engine, MemoryWiring.memoryBase());

        assertSame(first, again,
                "the install must be idempotent -- the CLI's engine builder and the "
                        + "daemon's wiring both call it, and two lifecycles on one "
                        + "engine would be two truths");
    }
}
