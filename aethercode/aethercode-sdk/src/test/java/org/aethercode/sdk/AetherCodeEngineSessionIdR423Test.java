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

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R423 -- the engine must hand the LIFECYCLE the session id the project
 * memory is filtered by.
 *
 * <p>This is a source-pin test on purpose: the wiring happens inside the
 * engine's query() flow, which needs a live engine, a live store and a
 * live app state -- a shape no unit test can hold without becoming a
 * second implementation of the engine. What is pinned here is the
 * INVARIANT: the id the writer records and the id the reader excludes
 * are the SAME value, and they come from the same place
 * ({@code appState}).
 */
class AetherCodeEngineSessionIdR423Test {

    private static final String ENGINE = "src/main/java/org/aethercode/sdk/AetherCodeEngine.java";

    private static String readSource() {
        try {
            return Files.readString(Path.of(ENGINE));
        } catch (Exception e) {
            throw new IllegalStateException("cannot read " + ENGINE, e);
        }
    }

    @Test
    void theEnginePushesTheSessionIdTheReaderExcludes() {
        assertThat(readSource())
                .as("the engine must bind appState.sessionId() to the memory lifecycle -- "
                        + "that is the id the project-memory reader excludes, so the writer "
                        + "has to record it")
                .contains("memoryLifecycle.setActiveSessionId(appState.sessionId());");
    }

    @Test
    void theSessionIdAndTheCwdComeFromTheSameAppState() {
        // two sources of truth for "which session is this" is how the
        // two sides ended up in different id spaces in the first place.
        String src = readSource();
        int cwd = count(src, "memoryLifecycle.setProjectCwd(appState.cwd().toString());");
        int sid = count(src, "memoryLifecycle.setActiveSessionId(appState.sessionId());");
        assertThat(cwd).as("one cwd binding").isEqualTo(1);
        assertThat(sid).as("one session-id binding").isEqualTo(1);
    }

    @Test
    void theReaderExcludesTheAppStateSessionId() {
        // the other half of the pair: the reader must exclude the id the
        // writer records.
        assertThat(readSource())
                .as("the project-memory reader must exclude appState.sessionId()")
                .contains("store.readProjectMemoryExcluding(cwd, sid);");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
