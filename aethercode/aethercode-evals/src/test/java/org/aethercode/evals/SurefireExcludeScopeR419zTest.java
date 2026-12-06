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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.evals;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419z: NO TEST CLASS MAY BE SILENTLY SWALLOWED BY THE BUILD.
 *
 * <p>★ WHAT HAPPENED ★ this module's surefire config excluded
 * {@code **}{@code /Drbench*Test.java} — a pattern written for adapter tests
 * that need python-side fixtures. There is <b>no file</b> matching it in
 * this tree, so the only thing it did was eat the <b>next</b> class that
 * happened to start with "Drbench": {@code DrbenchJudgeR419zTest}
 * compiled, its class file existed, its report was written by a
 * targeted run — and in the <b>whole reactor</b> it simply
 * <b>never ran</b>. The build was green. The gate was not running.
 *
 * <p>★ WHY THIS IS THE MOST EXPENSIVE KIND OF GREEN ★ a test that does
 * not run reports nothing, so the only symptom is a number that does
 * not move — and a number that does not move is exactly what a broken
 * measurement looks like too (Lesson: 「没观察到的检查不是通过的检查」).
 *
 * <p>★ THE RULE ★ an exclude pattern may only exclude a test file that
 * is <b>on the intentional list</b>. Anything else that matches is a
 * swallowed gate, and this test goes red.
 */
class SurefireExcludeScopeR419zTest {

    /**
     * The test files this module means to leave out of the unit cycle.
     *
     * <p>★ WHY THE LIST IS HERE AND NOT ONLY IN THE POM ★ the POM says
     * which files to skip; this says <b>which files are allowed to be
     * skipped</b>. A pattern that matches a file outside this list is a
     * rule eating the next thing that matches it.
     */
    private static final Set<String> INTENTIONALLY_EXCLUDED = Set.of(
            "DrbenchAdapterTest.java",
            "ContextbenchAdapterTest.java");

    @Test
    void noTestClassIsExcludedFromTheUnitCycleByAccident() throws Exception {
        Path pom = Path.of("pom.xml");
        assertTrue(Files.exists(pom),
                "the gate must read the REAL pom — if it found nothing because it "
                        + "looked in the wrong place, it would pass vacuously");

        List<String> excludes = excludePatterns(Files.readString(pom, StandardCharsets.UTF_8));

        List<String> swallowed = new ArrayList<>();
        for (Path file : testFiles()) {
            String name = file.getFileName().toString();
            if (!name.endsWith("Test.java")) continue;
            for (String exclude : excludes) {
                if (matches(exclude, name) && !INTENTIONALLY_EXCLUDED.contains(name)) {
                    swallowed.add(name + " (matches " + exclude + ")");
                }
            }
        }

        assertTrue(swallowed.isEmpty(),
                "★ these test classes are excluded from the build by a surefire "
                        + "pattern, so they NEVER RUN — the file compiles, the class "
                        + "exists, and the build stays green: " + swallowed
                        + " ⇒ either narrow the pattern in pom.xml or add the file to "
                        + "INTENTIONALLY_EXCLUDED here (the second one means you "
                        + "really meant to leave it out)");
    }

    @Test
    void thePomActuallyDeclaresItsExcludes() throws Exception {
        // ★ THE GATE MUST NOT BE VACUOUS ★ a pom with no excludes at all
        // would make the check above trivially true — so the pom is
        // required to still declare the two intentional ones, and the
        // test asserts they are the ONLY ones.
        List<String> excludes = excludePatterns(
                Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8));

        assertFalse(excludes.isEmpty(),
                "the module's surefire config must still declare its intentional "
                        + "excludes — otherwise this gate proves nothing");
        for (String exclude : excludes) {
            assertTrue(INTENTIONALLY_EXCLUDED.stream().anyMatch(n -> matches(exclude, n)),
                    "the exclude pattern " + exclude + " does not name any file on the "
                            + "intentional list — a pattern that names nothing is a "
                            + "pattern that will name the next thing that appears");
        }
    }

    /** the {@code <exclude>} values in the module's own pom */
    private static List<String> excludePatterns(String pomXml) {
        List<String> out = new ArrayList<>();
        Pattern p = Pattern.compile("<exclude>\\s*([^<]+?)\\s*</exclude>");
        var m = p.matcher(pomXml);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static List<Path> testFiles() throws Exception {
        Path root = Path.of("src", "test", "java");
        if (!Files.isDirectory(root)) return List.of();
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(p -> p.getFileName().toString().endsWith(".java")).toList();
        }
    }

    /**
     * Match a surefire path pattern against a FILE NAME.
     *
     * <p>Only the shapes this repo actually uses are supported:
     * {@code **}{@code /Name.java} and {@code Name.java}. A pattern this
     * matcher does not understand is treated as matching NOTHING —
     * a conservative reading, because the alternative (treat it as
     * matching everything) would make the gate red for a pattern the
     * gate cannot judge.
     */
    private static boolean matches(String pattern, String fileName) {
        String p = pattern.trim().replace('\\', '/');
        if (p.startsWith("**/")) p = p.substring(3);
        if (p.contains("/")) {
            // a path pattern: compare the tail only
            p = p.substring(p.lastIndexOf('/') + 1);
        }
        StringBuilder regex = new StringBuilder();
        for (char c : p.toCharArray()) {
            if (c == '*') regex.append("[^/]*");
            else if (c == '?') regex.append('.');
            else regex.append(Pattern.quote(String.valueOf(c)));
        }
        return fileName.matches(regex.toString());
    }
}
