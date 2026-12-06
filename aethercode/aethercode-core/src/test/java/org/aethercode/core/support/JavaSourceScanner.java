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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * R419x: ONE implementation of "read the code out of Java text".
 *
 * <p>★ WHY IT IS SHARED ★ a gate that reads source needs a
 * comment-stripper, and a comment-stripper is where the interesting
 * bugs live. R419v wrote one inside
 * {@code HookMechanismUniquenessR419vTest}; R419x needed the same
 * thing for a different gate. Two copies of a rule is two rules that
 * can drift — the repo has already paid for that lesson once (R415:
 * the "inside the cwd" test was written twice, and the two copies
 * were not the same rule). So the scanner lives here and both gates
 * use it.
 *
 * <p>★ WHAT IT GETS RIGHT ★
 *
 * <ul>
 *   <li>a string literal that merely LOOKS like a comment
 *       ({@code "/**"}, {@code "https://..."}) must not swallow the
 *       code after it — a truncated extraction is the most expensive
 *       kind of green, because every assertion over it passes
 *       VACUOUSLY (Lesson 1234);</li>
 *   <li>literal CONTENTS can be blanked, so a name spelled inside a
 *       string is prose, not a code reference — the two are different
 *       things and a gate must not confuse them;</li>
 *   <li>the scanner has its own self-test
 *       ({@code JavaSourceScannerTest}), because a scanner with no
 *       self-test has its bugs found by whichever gate happens to
 *       trip over them, which is not a plan (Lesson 1235).</li>
 * </ul>
 */
public final class JavaSourceScanner {

    private JavaSourceScanner() {}

    /**
     * Drop comments; optionally blank out literal CONTENTS.
     *
     * @param src           the Java source text
     * @param blankLiterals true to blank literal contents (so a name
     *                      inside a string is not a code reference),
     *                      false to keep them (so a reflective
     *                      {@code Class.forName("...")} IS seen)
     */
    public static String stripJava(String src, boolean blankLiterals) {
        if (src == null) return "";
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

    /** comments dropped AND literal contents blanked. */
    public static String codeOnly(String src) {
        return stripJava(src, true);
    }

    /** comments dropped, literal contents KEPT. */
    public static String codeWithLiterals(String src) {
        return stripJava(src, false);
    }

    /**
     * ★ R419z: THE SAME RULES, APPLIED TO A FILE ★
     *
     * <p>★ WHY A FILE-SIZED ENTRY POINT ★ a gate that reads a whole
     * PACKAGE needs two things: the list of files, and the code of
     * each one. The code of each one must go through the SAME
     * stripper — a second, slightly different stripper inside the
     * gate is how "the gate did not see the code" becomes a green
     * test. So both live here, next to the rules they apply.
     *
     * @param file the file to read
     * @return its code: comments dropped, literal contents blanked
     * @throws IOException when the file cannot be read
     */
    public static String codeOnly(Path file) throws IOException {
        return codeOnly(Files.readString(file, StandardCharsets.UTF_8));
    }

    /**
     * Every {@code .java} file under a directory, sorted by path.
     *
     * @param dir the directory to walk
     * @return the files; empty when the directory does not exist
     * @throws IOException when the directory cannot be walked
     */
    public static List<Path> javaFiles(Path dir) throws IOException {
        if (dir == null || !Files.isDirectory(dir)) return List.of();
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
    }
}
