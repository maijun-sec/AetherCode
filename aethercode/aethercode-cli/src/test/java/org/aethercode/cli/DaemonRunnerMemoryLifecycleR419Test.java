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
import java.util.ArrayList;
import java.util.List;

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
 *
 * <p>★ R430: the pins were re-pointed at the RESPONSIBILITY and the
 * BEHAVIOUR, not at the old spelling. The old pin asserted the literal
 * call text {@code wireMemoryLifecycle(engine, methods, memoryStore)};
 * R430 changed the helper's signature (the store is shared now, so it
 * is no longer a parameter) ⇒ the pin broke on a SPELLING change while
 * the invariant it protects was still true. ⇒ a stale pin is fixed by
 * pinning what the code must DO, never how it used to be written.
 *
 * <p>★ AND THE READER MUST READ CODE, NOT PROSE ★ the first version of
 * this pin found the method bodies with a bare brace counter over the
 * raw file. That reader is WRONG in a way that looks right: the
 * daemon's javadoc mentions {@code private static int runInternal(}
 * (inside a {@code {@code ...}} tag), so the first "signature" hit was
 * a COMMENT — and the brace counter then started counting from
 * whatever {@code &#123;} came next in the file, ran off the end, and
 * threw {@code StringIndexOutOfBounds}. A reader that mis-locates its
 * target is worse than no reader: it fails for the wrong reason, and
 * "the pin is red" then says nothing about the code. ⇒ everything
 * below is read off a COPY of the file with comments and string
 * literals blanked out, so a mention in prose can never be mistaken
 * for code.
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

    /**
     * a copy of the source with comments and string/char literals blanked
     * out (spaces, so the length is unchanged).
     *
     * <p>Why: a pin that reads the raw file counts PROSE. The daemon's
     * javadoc names its own methods, its own old signatures and its own
     * RPC names — a reader that cannot tell code from prose finds
     * "the call" in a comment that explains why the call was removed.
     */
    private static String codeOnly(String src) {
        char[] out = src.toCharArray();
        int i = 0;
        int n = out.length;
        while (i < n) {
            char c = out[i];
            if (c == '/' && i + 1 < n && out[i + 1] == '/') {
                while (i < n && out[i] != '\n') {
                    out[i] = ' ';
                    i++;
                }
            } else if (c == '/' && i + 1 < n && out[i + 1] == '*') {
                out[i] = ' ';
                out[i + 1] = ' ';
                i += 2;
                while (i < n && !(out[i] == '*' && i + 1 < n && out[i + 1] == '/')) {
                    if (out[i] != '\n') {
                        out[i] = ' ';
                    }
                    i++;
                }
                if (i < n) {
                    out[i] = ' ';
                    out[i + 1] = ' ';
                    i += 2;
                }
            } else if (c == '"' && i + 2 < n && out[i + 1] == '"' && out[i + 2] == '"') {
                // a text block
                i += 3;
                while (i < n && !(out[i] == '"' && i + 2 < n && out[i + 1] == '"' && out[i + 2] == '"')) {
                    if (out[i] != '\n') {
                        out[i] = ' ';
                    }
                    i++;
                }
                for (int k = 0; k < 3 && i < n; k++, i++) {
                    out[i] = ' ';
                }
            } else if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < n) {
                    char d = out[i];
                    if (d == '\\') {
                        out[i] = ' ';
                        if (i + 1 < n) {
                            out[i + 1] = ' ';
                        }
                        i += 2;
                        continue;
                    }
                    if (d == quote) {
                        break;
                    }
                    if (d != '\n') {
                        out[i] = ' ';
                    }
                    i++;
                }
                if (i < n) {
                    i++;
                }
            } else {
                i++;
            }
        }
        return new String(out);
    }

    /** the index of the '}' that closes the '{' at {@code openIndex} —
     *  over code only, so a brace inside a string cannot close it. */
    private static int matchingBrace(String code, int openIndex) {
        int depth = 0;
        for (int i = openIndex; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** the bodies of every method whose declaration starts with the given
     *  signature — a signature can have several overloads, and the one that
     *  matters is the one that carries the call. */
    private static List<String> methodBodies(String code, String signature) {
        List<String> out = new ArrayList<>();
        int from = 0;
        while (true) {
            int i = code.indexOf(signature, from);
            if (i < 0) {
                return out;
            }
            from = i + signature.length();
            int open = code.indexOf("{", i);
            if (open < 0) {
                continue;
            }
            int close = matchingBrace(code, open);
            if (close < 0) {
                continue;
            }
            out.add(code.substring(open, close + 1));
        }
    }

    /** does any of these methods call the helper? */
    private static boolean anyCalls(List<String> bodies, String call) {
        for (String b : bodies) {
            if (b.contains(call)) {
                return true;
            }
        }
        return false;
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

    @Test
    void theStdioTransportWiresTheMemoryLifecycle() {
        assertThat(anyCalls(methodBodies(codeOnly(readSource()), "static int runInternal("),
                "wireMemoryLifecycle("))
                .as("the stdio daemon must install the memory lifecycle")
                .isTrue();
    }

    @Test
    void theHttpTransportWiresTheMemoryLifecycleToo() {
        assertThat(anyCalls(methodBodies(codeOnly(readSource()), "static int runHttp("),
                "wireMemoryLifecycle("))
                .as("the HTTP+WS daemon must install the memory lifecycle too — "
                        + "it is the transport the desktop uses")
                .isTrue();
    }

    @Test
    void bothTransportsGoThroughOneHelper() {
        // two copies of the wiring are two answers to one question,
        // and they drift — that is how the HTTP path ended up without
        // a lifecycle in the first place.
        String code = codeOnly(readSource());
        int definition = count(code, "private static void wireMemoryLifecycle(");
        int calls = count(code, "wireMemoryLifecycle(") - definition;
        assertThat(definition)
                .as("there must be exactly ONE helper that wires the lifecycle")
                .isEqualTo(1);
        assertThat(calls)
                .as("both transports must call that one helper")
                .isEqualTo(2);
    }

    @Test
    void theHelperInstallsTheLifecycleOnTheEngine() {
        // ★ THE BEHAVIOUR, NOT THE SPELLING ★ the helper used to create
        // the lifecycle itself; R430 moved that into MemoryWiring (the
        // store is shared, the lifecycle is per engine) ⇒ the invariant
        // is "the helper puts a lifecycle on the engine", whatever the
        // helper calls to do it.
        List<String> bodies = methodBodies(codeOnly(readSource()), "private static void wireMemoryLifecycle(");
        assertThat(bodies).as("the helper must exist").hasSize(1);
        assertThat(bodies.get(0))
                .as("the helper must install the lifecycle on the engine")
                .contains("MemoryWiring.installOn(engine");
    }

    @Test
    void theReaderSeesTheRealCodeAndNotTheProse() {
        // the reader is the instrument here, so the instrument gets its
        // own test: the daemon's javadoc NAMES runInternal and
        // wireMemoryLifecycle ⇒ a reader that counted prose would find
        // several "declarations" and several "calls" that are not there.
        String code = codeOnly(readSource());
        assertThat(count(code, "private static void wireMemoryLifecycle("))
                .as("the helper must be declared exactly once in CODE")
                .isEqualTo(1);
        assertThat(count(code, "wireMemoryLifecycle("))
                .as("one declaration + two call sites")
                .isEqualTo(3);
    }
}
