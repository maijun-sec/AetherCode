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

package org.aethercode.core.support;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419x: the shared source scanner's SELF-TEST.
 *
 * <p>★ WHY THE SELF-TEST LIVES NEXT TO THE SCANNER ★ a scanner with
 * no self-test has its bugs found by whichever gate happens to trip
 * over them, which is not a plan (Lesson 1235). And the bugs are not
 * hypothetical: this repository contains string literals that LOOK
 * like comments — {@code "/**"} (a javadoc-marker search) and
 * {@code "https://..."} (provider base URLs). A naive stripper
 * swallows the code after the first one and deletes the rest of the
 * line after the second, and then every assertion over that region
 * passes VACUOUSLY.
 *
 * <p>This test was moved here from
 * {@code HookMechanismUniquenessR419vTest} when the scanner was
 * extracted for a second gate. It was MOVED, not dropped: a gate
 * without its scanner's self-test is a gate with a blind spot.
 */
class JavaSourceScannerTest {

    @Test
    void theScannerItselfIsNotBlind() {
        String src = """
                String marker = "/**";
                String url = "https://example.com";
                ToolHookRegistry registry = new ToolHookRegistry();
                """;

        String code = JavaSourceScanner.codeOnly(src);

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

    @Test
    void literalContentsCanBeKeptWhenTheyMatter() {
        // A reflective reference is a REAL reference even though it is
        // spelled as a string — so the scanner has a mode that keeps
        // literal contents.
        String src = """
                Class<?> c = Class.forName("org.aethercode.core.tool.ToolHook");
                """;

        assertThat(JavaSourceScanner.codeOnly(src))
                .as("blanked mode must not see a name inside a literal")
                .doesNotContain("org.aethercode.core.tool.ToolHook");
        assertThat(JavaSourceScanner.codeWithLiterals(src))
                .as("kept mode MUST see a reflective reference")
                .contains("org.aethercode.core.tool.ToolHook");
    }

    @Test
    void aCommentIsRemovedEntirely() {
        String src = """
                // a line comment mentioning ToolHookRegistry
                /* a block comment mentioning ToolHookRegistry */
                int x = 1;
                """;

        String code = JavaSourceScanner.codeOnly(src);

        assertThat(code)
                .as("a name mentioned in a comment is prose, not a code reference")
                .doesNotContain("ToolHookRegistry");
        assertThat(code).contains("int x = 1;");
    }

    /**
     * ★ R419z: THE FILE-SIZED ENTRY POINTS ARE COVERED TOO ★ a
     * self-test that only covers the string overload leaves the file
     * overload untested — and an untested path into the scanner is
     * exactly the kind of hole this scanner exists to close.
     */
    @Test
    void theFileSizedEntryPointsApplyTheSameRules() throws Exception {
        Path dir = Files.createTempDirectory("scanner-selftest");
        try {
            Path java = dir.resolve("Sample.java");
            Files.writeString(java, """
                    // a comment mentioning ToolHookRegistry
                    class Sample {
                        String marker = "/**";
                        int x = 1;
                    }
                    """, StandardCharsets.UTF_8);
            Path other = dir.resolve("notes.txt");
            Files.writeString(other, "not java", StandardCharsets.UTF_8);

            assertThat(JavaSourceScanner.codeOnly(java))
                    .as("the file overload must drop comments and blank literal "
                            + "contents, exactly like the string overload")
                    .doesNotContain("ToolHookRegistry")
                    .doesNotContain("/**")
                    .contains("int x = 1;");

            assertThat(JavaSourceScanner.javaFiles(dir))
                    .as("the file walk must return only .java files")
                    .containsExactly(java);
        } finally {
            deleteTree(dir);
        }
    }

    @Test
    void walkingAMissingDirectoryYieldsNothingRatherThanFailing() throws Exception {
        assertThat(JavaSourceScanner.javaFiles(Path.of("no-such-dir-here")))
                .as("a gate that walks a package must not blow up when the "
                        + "package is not where it expected — but it must also not "
                        + "silently pass, which is why the caller asserts on the "
                        + "file COUNT as well")
                .isEmpty();
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        }
    }
}
