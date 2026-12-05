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

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419n (B7): the daemon-side wiring of the red-flag gate.
 *
 * <p>★ WHAT IS PINNED ★ (a) the gate is OPT-IN — a daemon started
 * without {@code AETHERCODE_RED_FLAG_RESAMPLE} must behave exactly as
 * before (the gate defers the turn's text, which changes the streaming
 * shape, so it must never be switched on silently); (b) both daemon
 * paths (stdio and HTTP) install it — the HTTP path is the one the
 * desktop and the RAG driver use, so a gate wired only into stdio
 * would be a feature that never fires.
 */
class DaemonRunnerRedFlagGateR419nTest {

    @Test
    void theGateIsOptIn() {
        assertTrue(!DaemonRunner.redFlagGateEnabled(null),
                "no env var must mean no gate");
        assertTrue(!DaemonRunner.redFlagGateEnabled(""),
                "an empty env var must mean no gate");
        assertTrue(!DaemonRunner.redFlagGateEnabled("0"),
                "0 must mean no gate");
        assertTrue(!DaemonRunner.redFlagGateEnabled("off"),
                "an unrecognised value must mean no gate");
        assertTrue(DaemonRunner.redFlagGateEnabled("1"));
        assertTrue(DaemonRunner.redFlagGateEnabled("true"));
        assertTrue(DaemonRunner.redFlagGateEnabled("YES"));
    }

    @Test
    void aBlankRuleListMeansTheDefaultSetNotNoGate() {
        assertNull(DaemonRunner.parseRedFlagRules(null),
                "a blank rule list must fall back to the gate's default set");
        assertNull(DaemonRunner.parseRedFlagRules("   "));
        assertNull(DaemonRunner.parseRedFlagRules(",,"));
        assertEquals(Set.of("EMPTY", "REPEAT_RUN"),
                DaemonRunner.parseRedFlagRules("EMPTY, REPEAT_RUN"));
    }

    @Test
    void theResampleBudgetIsParsedAndBounded() {
        assertEquals(2, DaemonRunner.parseMaxResamples(null, 2));
        assertEquals(2, DaemonRunner.parseMaxResamples("", 2));
        assertEquals(2, DaemonRunner.parseMaxResamples("not a number", 2));
        assertEquals(3, DaemonRunner.parseMaxResamples(" 3 ", 2));
        assertEquals(0, DaemonRunner.parseMaxResamples("-1", 2),
                "a negative budget must clamp to 0, not become a huge number");
    }

    @Test
    void bothDaemonPathsInstallTheGate() throws Exception {
        Path src = Path.of("src", "main", "java", "org", "aethercode", "cli", "DaemonRunner.java");
        assertTrue(Files.exists(src), "DaemonRunner.java must be readable at " + src.toAbsolutePath());
        String text = Files.readString(src);
        int calls = count(text, "installRedFlagGate(engine,");
        assertTrue(calls >= 2,
                "the gate must be installed on BOTH daemon paths (stdio and HTTP); found "
                        + calls + " call sites");
        assertTrue(text.contains("AETHERCODE_RED_FLAG_RESAMPLE"),
                "the opt-in env var must be read");
    }

    private static int count(String haystack, String needle) {
        int n = 0, i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
