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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — BOTH daemon transports must wire the memory LIFECYCLE.
 *
 * <p>The HTTP+WS daemon is the one the desktop actually talks to. It
 * built a {@code LayeredMemoryStore} and registered the
 * {@code memory/*} RPCs, but never created a
 * {@code MemoryLifecycle} — so on that transport the memory recalled
 * nothing, the audit log stayed empty, and the periodic decay never
 * ran. The memory's PLUMBING was present and its BEHAVIOUR was not:
 * the exact shape of failure the gap register calls "mechanism in,
 * data does not arrive".
 *
 * <p>This is a source-pin test on purpose: the wiring happens inside
 * a daemon bootstrap that needs a live port, a live store and a live
 * engine — a shape no unit test can hold without becoming a second
 * implementation of the daemon. What is pinned here is the
 * INVARIANT: both transports go through the SAME helper, so they
 * cannot drift apart again.
 */
class DaemonRunnerMemoryLifecycleR419Test {

    private static final String DAEMON = "src/main/java/org/aethercode/cli/DaemonRunner.java";

    private static String readSource() {
        try {
            return Files.readString(Path.of(DAEMON));
        } catch (Exception e) {
            throw new IllegalStateException("cannot read " + DAEMON, e);
        }
    }

    @Test
    void theStdioTransportWiresTheMemoryLifecycle() {
        assertThat(readSource())
                .as("the stdio daemon must install the memory lifecycle")
                .contains("wireMemoryLifecycle(engine, methods, memoryStore)");
    }

    @Test
    void theHttpTransportWiresTheMemoryLifecycleToo() {
        String src = readSource();
        assertThat(src)
                .as("the HTTP+WS daemon must install the memory lifecycle too — "
                        + "it is the transport the desktop uses")
                .contains("wireMemoryLifecycle(engine, http.methods(), httpMemoryStore)");
    }

    @Test
    void bothTransportsGoThroughOneHelper() {
        // two copies of the wiring are two answers to one question,
        // and they drift — that is how the HTTP path ended up without
        // a lifecycle in the first place.
        String src = readSource();
        int definition = count(src, "private static void wireMemoryLifecycle(");
        int calls = count(src, "wireMemoryLifecycle(") - definition;
        assertThat(definition)
                .as("there must be exactly ONE helper that wires the lifecycle")
                .isEqualTo(1);
        assertThat(calls)
                .as("both transports must call that one helper")
                .isEqualTo(2);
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
