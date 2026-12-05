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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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

import org.aethercode.core.tool.Tool;
import org.aethercode.core.transcript.SessionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * R419c — ★ a P0 R419 introduced, found by running the sdk module's FULL
 * test suite instead of only the R419-filtered one.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>R419 wanted the tools to learn where a session's transcript lives, and
 * added this line to {@code attachSessionStore()}:
 *
 * <pre>
 * this.streamingToolExecutor.withSessionTranscriptResolver(...)
 * </pre>
 *
 * <p>But {@code attachSessionStore()} is called by the CONSTRUCTOR — and the
 * constructor calls it long BEFORE {@code streamingToolExecutor} is built
 * (the field is assigned a few hundred lines further down). So the call
 * dereferenced a null field and <b>every engine built with a session store
 * died with a NullPointerException during construction</b>.
 *
 * <p>That is not a test-only shape: {@code SessionManager.getOrCreate} /
 * {@code SessionManager.create} build their engine through a factory, so the
 * whole session-manager path — the one the daemon's {@code createEngine}
 * RPC and the desktop's "+ New Session" button use — went down with it.
 *
 * <h2>★ WHY IT WASN'T CAUGHT ★</h2>
 * <p>R419's acceptance ran {@code -Dtest=*R419Test}. The five sdk test
 * classes that build an engine with a session store
 * ({@code AetherCodeEngineR178Test}, {@code AetherCodeEngineR398Test},
 * {@code AetherCodeEngineCheckpointR403Test},
 * {@code AetherCodeEngineVerdictR412Test}, {@code SessionManagerR151Test})
 * are not in that filter — so they had been red since R419 and nobody
 * looked.
 *
 * <p>The fix moves the resolver installation into its own method and calls
 * it right after the executor is built. These tests pin the invariant that
 * came out of it.
 */
class AetherCodeEngineSessionStoreWiringR419cTest {

    private static AetherCodeEngine engineFor(Path cwd, SessionStore store) {
        return new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .sessionStore(store)
                .build();
    }

    @Test
    void buildingAnEngineWithASessionStoreMustNotThrow(@TempDir Path cwd) {
        SessionStore store = new SessionStore(cwd.resolve("sessions"));

        assertThatCode(() -> engineFor(cwd, store))
                .as("★ an engine with a session store must survive construction")
                .doesNotThrowAnyException();
    }

    @Test
    void theSessionManagerPathMustNotThrow(@TempDir Path cwd) {
        // The production shape: the daemon hands SessionManager a factory
        // that builds engines with the daemon's session store.
        SessionStore store = new SessionStore(cwd.resolve("sessions"));
        SessionManager.EngineFactory factory = sid -> engineFor(cwd, store);
        SessionManager sm = new SessionManager(factory);

        assertThatCode(() -> sm.create("2024-12-01T09-00-00Z_r419c"))
                .as("★ the session-manager path must survive construction")
                .doesNotThrowAnyException();
        assertThat(sm.get("2024-12-01T09-00-00Z_r419c")).isNotNull();
    }
}
