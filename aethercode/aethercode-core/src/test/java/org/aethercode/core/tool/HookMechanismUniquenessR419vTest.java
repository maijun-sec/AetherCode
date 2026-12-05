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

package org.aethercode.core.tool;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419v (A10): the repository must carry exactly ONE hook mechanism.
 *
 * <p>★ WHAT WAS WRONG ★ the repo had two: the live one
 * ({@code org.aethercode.hooks.Hook} in {@code aethercode-hooks}) and
 * a legacy one ({@code core.tool.ToolHook} + {@code ToolHookRegistry}
 * + {@code ToolTimeoutEnforcer} in {@code aethercode-core}). The
 * legacy one had <b>zero production callers</b> — the registry was
 * constructed only in its own unit tests, and the tool executor reads
 * {@code StreamingToolExecutor.HookBridge}, not that registry. So a
 * reader of the repo could not tell which mechanism was live, and a
 * bug could hide in the dead one.
 *
 * <p>★ WHY AN INVERTED INVARIANT ★ pinning "the live mechanism must
 * exist" would only catch a rename of one specific name; pinning
 * "the legacy one must not come back" catches the real defect — a
 * second hook system — and tolerates every spelling of the live one.
 * (Lesson 1237: an inverted invariant is often stronger.)
 *
 * <p>★ WHY THE SCANNER IS LITERAL-AWARE ★ the sources are allowed to
 * <i>mention</i> the legacy names (the prose that explains why it is
 * gone); what must not exist is <i>code</i> that uses it. Reading code
 * out of Java text is the delicate part: a literal that merely looks
 * like a comment must not be able to swallow the code after it.
 */
class HookMechanismUniquenessR419vTest {

    /** the legacy mechanism's names, in code. */
    private static final List<String> LEGACY_NAMES = List.of(
            "core.tool.ToolHook",
            "ToolHookRegistry",
            "ToolTimeoutEnforcer");

    /**
     * the legacy mechanism's fully-qualified name — checked against the
     * view that KEEPS literal contents, because a reflective
     * {@code Class.forName("org.aethercode.core.tool.ToolHook")} is a
     * real reference even though it is spelled as a string.
     */
    private static final String LEGACY_FQN = "org.aethercode.core.tool.ToolHook";

    /** file names the legacy mechanism owned. */
    private static final List<String> LEGACY_FILES = List.of(
            "ToolHook.java",
            "ToolHookRegistry.java",
            "ToolTimeoutEnforcer.java");

    @Test
    void theLegacyHookMechanismIsNotInTheMainSources() throws IOException {
        Path root = Path.of("src", "main", "java");
        assertThat(Files.isDirectory(root))
                .as("the gate must read the REAL sources — if it found nothing "
                        + "because it looked in the wrong place, it would pass "
                        + "vacuously")
                .isTrue();

        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String name = f.getFileName().toString();
                if (LEGACY_FILES.contains(name)) {
                    hits.add("FILE " + root.relativize(f));
                }
                String raw = Files.readString(f, StandardCharsets.UTF_8);
                String code = stripJava(raw, true);
                String codeWithLiterals = stripJava(raw, false);
                for (String needle : LEGACY_NAMES) {
                    if (code.contains(needle)) {
                        hits.add(root.relativize(f) + " -> " + needle);
                    }
                }
                if (codeWithLiterals.contains(LEGACY_FQN)) {
                    hits.add(root.relativize(f) + " -> " + LEGACY_FQN);
                }
            }
        }

        assertThat(hits)
                .as("the legacy core.tool.ToolHook mechanism is back. A second hook "
                        + "system is a second place for a bug to hide, and a reader "
                        + "cannot tell which one is live.")
                .isEmpty();
    }

    @Test
    void theLiveMechanismIsStillTheOnlyOne() throws IOException {
        // the other direction: the LIVE hook seam the executor reads
        // must still be there. Without this, the gate above would also
        // pass on a tree where nobody hooks anything.
        Path exec = Path.of("src", "main", "java", "org", "aethercode", "core",
                "engine", "StreamingToolExecutor.java");
        assertThat(Files.exists(exec)).isTrue();
        String code = stripJava(Files.readString(exec, StandardCharsets.UTF_8), true);
        assertThat(code)
                .as("the live hook seam must survive")
                .contains("HookBridge");
    }

    /**
     * ★ THE SCANNER'S OWN SELF-TEST ★ a scanner with no self-test has
     * its bugs found by whichever gate happens to trip over them, which
     * is not a plan (Lesson 1235). Two literal shapes that LOOK like
     * comments are used in this very tree:
     *
     * <ul>
     *   <li>{@code "/**"} — a real string literal (a javadoc marker
     *       search). A naive block-comment stripper (slash-star,
     *       anything, slash-star) reads it as the start of a block
     *       comment and swallows everything up to the next closing
     *       marker — a TRUNCATED extraction, which is the most
     *       expensive kind of green (Lesson 1234): the gate would
     *       pass because it stopped reading.</li>
     *   <li>{@code "https://..."} — a real string literal (provider
     *       base URLs). A naive line-comment stripper reads the rest of
     *       that line as a comment and deletes code with it.</li>
     * </ul>
     */
    @Test
    void theScannerItselfIsNotBlind() {
        String src = """
                String marker = "/**";
                String url = "https://example.com";
                ToolHookRegistry registry = new ToolHookRegistry();
                """;

        String code = stripJava(src, true);

        assertThat(code)
                .as("a literal that looks like a block comment must not swallow "
                        + "the code after it")
                .contains("ToolHookRegistry");
        assertThat(code)
                .as("a literal that looks like a line comment must not delete the "
                        + "rest of its line")
                .contains("String url");
        assertThat(code)
                .as("literal CONTENTS are blanked, so a legacy name spelled inside a "
                        + "string is prose, not a code reference")
                .doesNotContain("/**");
    }

    /**
     * Drop comments; optionally blank out literal CONTENTS.
     *
     * <p>★ WHY CONTENTS ARE BLANKED ★ a legacy name inside a string
     * literal is not a code reference — it is prose, and the gate must
     * not fire on prose. Blanking keeps the two apart.
     *
     * <p>★ WHY THE LITERALS ARE PARSED AT ALL ★ the scanner has to
     * know where a literal ends, or a literal's own {@code //} or
     * {@code /*} ends the comment early and the rest of the file is
     * read as prose (and a real code reference after it is invisible).
     */
    private static String stripJava(String src, boolean blankLiterals) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);

            // line comment
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            // block comment
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                i = (end < 0) ? n : end + 2;
                out.append(' ');
                continue;
            }
            // string / text block
            if (c == '"') {
                boolean textBlock = i + 2 < n
                        && src.charAt(i + 1) == '"' && src.charAt(i + 2) == '"';
                int delimLen = textBlock ? 3 : 1;
                int j = i + delimLen;
                while (j < n) {
                    if (src.charAt(j) == '\\' && j + 1 < n) {
                        j += 2;
                        continue;
                    }
                    if (!textBlock && src.charAt(j) == '"') {
                        j++;
                        break;
                    }
                    if (textBlock && src.charAt(j) == '"' && j + 2 < n
                            && src.charAt(j + 1) == '"' && src.charAt(j + 2) == '"') {
                        j += 3;
                        break;
                    }
                    j++;
                }
                int contentEnd = Math.min(j - delimLen, n);
                out.append(src, i, i + delimLen);
                for (int k = i + delimLen; k < contentEnd; k++) {
                    char d = src.charAt(k);
                    out.append(blankLiterals ? (d == '\n' ? '\n' : ' ') : d);
                }
                out.append(src, contentEnd, Math.min(contentEnd + delimLen, n));
                i = Math.min(contentEnd + delimLen, n);
                continue;
            }
            // char literal
            if (c == '\'') {
                int j = i + 1;
                while (j < n) {
                    if (src.charAt(j) == '\\' && j + 1 < n) {
                        j += 2;
                        continue;
                    }
                    if (src.charAt(j) == '\'') {
                        j++;
                        break;
                    }
                    j++;
                }
                out.append('\'');
                for (int k = i + 1; k < Math.min(j - 1, n); k++) {
                    char d = src.charAt(k);
                    out.append(blankLiterals ? (d == '\n' ? '\n' : ' ') : d);
                }
                out.append('\'');
                i = Math.min(j, n);
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
