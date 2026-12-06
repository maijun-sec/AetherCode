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

package org.aethercode.evals;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 *
 * <p>★ R420a: THE READER WAS READING THE WRONG THING ★ the first version
 * of this gate read <b>every</b> {@code <exclude>} element in the pom with
 * a regex. That is only correct while the pom happens to contain exactly
 * one plugin with excludes. Adding the shade plugin (which filters
 * {@code META-INF/*.SF} and friends out of the packaged jar) made the
 * gate red on a pattern that <b>cannot swallow a test class</b> — it
 * filters jar signatures, not test files.
 * <br>
 * The lesson is the one R384 already wrote down: <b>a contract pin must
 * follow the implementation, and an INVERTED invariant is often
 * stronger</b>. The invariant here is "<b>a surefire exclude</b> may only
 * name a file on the intentional list" — so the reader must read
 * <b>surefire's</b> excludes, not the pom's excludes. Reading more than
 * the invariant needs makes the gate lie about what it protects.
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

        List<String> excludes = effectiveSurefireExcludes(pom);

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
        SurefireConfig own = surefireConfig(Path.of("pom.xml"));

        assertTrue(own.pluginPresent(),
                "the module's pom must declare maven-surefire-plugin — without it "
                        + "this gate would be looking at nothing and proving nothing");
        assertFalse(own.excludes().isEmpty(),
                "the module's surefire config must still declare its intentional "
                        + "excludes — otherwise this gate proves nothing");
        for (String exclude : own.excludes()) {
            assertTrue(INTENTIONALLY_EXCLUDED.stream().anyMatch(n -> matches(exclude, n)),
                    "the surefire exclude pattern " + exclude + " does not name any file on the "
                            + "intentional list — a pattern that names nothing is a "
                            + "pattern that will name the next thing that appears");
        }
    }

    /**
     * R420a: the intentional list and the pom's surefire excludes must
     * describe <b>the same set</b> — in both directions.
     *
     * <p>One direction is not enough: a pom that quietly dropped an
     * intentional exclusion would leave the first test above passing
     * (nothing is swallowed) while the excluded adapter test quietly
     * started running again in a shape nobody intended.
     */
    @Test
    void theIntentionalListAndThePomExcludesAgreeInBothDirections() throws Exception {
        List<String> surefire = surefireConfig(Path.of("pom.xml")).excludes();

        Set<String> named = new LinkedHashSet<>();
        for (String exclude : surefire) {
            for (String candidate : INTENTIONALLY_EXCLUDED) {
                if (matches(exclude, candidate)) named.add(candidate);
            }
        }

        assertEquals(INTENTIONALLY_EXCLUDED, named,
                "the pom's surefire excludes and this gate's intentional list must name "
                        + "the SAME files — the pom says what to skip, this says what is "
                        + "allowed to be skipped, and a file that appears in one but not "
                        + "the other is a rule that has quietly changed");
    }

    /**
     * R420a: THE READER MUST READ SUREFIRE, NOT "THE POM".
     *
     * <p>This is the regression test for the bug that stopped the whole
     * reactor: the shade plugin also writes {@code <exclude>} elements
     * (jar signature files), and the old reader swallowed them.
     */
    @Test
    void theGateReadsSurefireOnlyAndNotEveryExcludeInThePom() throws Exception {
        Path pom = Path.of("pom.xml");

        List<String> everyExclude = allExcludeElements(pom);
        List<String> surefire = surefireConfig(pom).excludes();

        List<String> notATestExclusion = everyExclude.stream()
                .filter(e -> !INTENTIONALLY_EXCLUDED.stream().anyMatch(n -> matches(e, n)))
                .toList();

        // ★ THE TEST MUST NOT PASS VACUOUSLY ★ if the pom stopped having
        // any non-test <exclude>, this test would assert nothing at all.
        assertFalse(notATestExclusion.isEmpty(),
                "the pom must still contain at least one <exclude> that is NOT a test-file "
                        + "exclusion — otherwise this test proves nothing and would keep "
                        + "passing after the very bug it guards is gone");

        for (String exclude : notATestExclusion) {
            assertFalse(surefire.contains(exclude),
                    "a non-surefire <exclude> leaked into the surefire exclude set: " + exclude
                            + " ⇒ the reader is looking at the whole pom instead of surefire's "
                            + "configuration, so it will go red on patterns that cannot swallow "
                            + "a test class");
        }
    }

    /**
     * R420a: A PARENT-LEVEL EXCLUDE APPLIES TO THIS MODULE TOO.
     *
     * <p>The old gate read only this module's own pom, so a surefire
     * exclude declared in {@code ../pom.xml} could swallow this
     * module's test classes with nothing red anywhere. The reader now
     * walks the parent chain, and this test is its self-test: it builds
     * a synthetic two-level pom tree and asserts the parent's pattern
     * really shows up in the effective set.
     */
    @Test
    void aParentLevelExcludeIsPartOfTheEffectiveSet() throws Exception {
        Path dir = Files.createTempDirectory("surefire-exclude-chain");
        Path parent = dir.resolve("pom.xml");
        Path childDir = dir.resolve("child");
        Path child = childDir.resolve("pom.xml");
        Files.createDirectories(childDir);

        Files.writeString(parent,
                "<project><modelVersion>4.0.0</modelVersion>"
                        + "<build><plugins><plugin>"
                        + "<artifactId>maven-surefire-plugin</artifactId>"
                        + "<configuration><excludes>"
                        + "<exclude>**/ParentOnlyTest.java</exclude>"
                        + "</excludes></configuration>"
                        + "</plugin></plugins></build></project>");
        Files.writeString(child,
                "<project><modelVersion>4.0.0</modelVersion>"
                        + "<parent><relativePath>../pom.xml</relativePath></parent>"
                        + "<build><plugins><plugin>"
                        + "<artifactId>maven-surefire-plugin</artifactId>"
                        + "<configuration><excludes>"
                        + "<exclude>**/ChildOnlyTest.java</exclude>"
                        + "</excludes></configuration>"
                        + "</plugin></plugins></build></project>");

        List<String> effective = effectiveSurefireExcludes(child);

        assertTrue(effective.contains("**/ChildOnlyTest.java"),
                "the module's own surefire exclude must be in the effective set: " + effective);
        assertTrue(effective.contains("**/ParentOnlyTest.java"),
                "a parent's surefire exclude applies to the child module too, so it must be "
                        + "in the effective set: " + effective);
    }

    /** the surefire configuration found in one pom */
    private record SurefireConfig(boolean pluginPresent, List<String> excludes) {
        static SurefireConfig empty() {
            return new SurefireConfig(false, List.of());
        }
    }

    /**
     * The effective surefire excludes for a module: its own pom plus
     * every ancestor pom's (a parent's surefire configuration is
     * inherited, and its excludes apply to the child module).
     */
    private static List<String> effectiveSurefireExcludes(Path modulePom) throws Exception {
        List<String> out = new ArrayList<>(surefireConfig(modulePom).excludes());
        for (Path ancestor : parentChain(modulePom)) {
            out.addAll(surefireConfig(ancestor).excludes());
        }
        return out;
    }

    /**
     * The ancestor poms of a pom, nearest first, following
     * {@code <parent><relativePath>}.
     *
     * <p>The walk stops when the pom declares no parent, or when the
     * declared relative path does not exist — it never guesses a path.
     */
    private static List<Path> parentChain(Path pom) throws Exception {
        List<Path> out = new ArrayList<>();
        Path current = pom.toAbsolutePath().normalize();
        while (true) {
            Element root = parse(current);
            Element parent = firstChild(root, "parent");
            if (parent == null) return out;
            String relative = childText(parent, "relativePath");
            Path base = relative == null || relative.isBlank()
                    ? current.getParent().resolve("pom.xml")
                    : current.getParent().resolve(relative).normalize();
            if (!Files.exists(base)) return out;
            out.add(base);
            current = base;
        }
    }

    /** the surefire plugin's excludes in one pom (empty if it declares none) */
    private static SurefireConfig surefireConfig(Path pom) throws Exception {
        if (!Files.exists(pom)) return SurefireConfig.empty();
        Element root = parse(pom);
        List<String> excludes = new ArrayList<>();
        boolean present = false;
        NodeList plugins = root.getElementsByTagName("plugin");
        for (int i = 0; i < plugins.getLength(); i++) {
            Element plugin = (Element) plugins.item(i);
            if (!"maven-surefire-plugin".equals(childText(plugin, "artifactId"))) continue;
            present = true;
            NodeList found = plugin.getElementsByTagName("exclude");
            for (int j = 0; j < found.getLength(); j++) {
                String value = found.item(j).getTextContent().trim();
                if (!value.isEmpty()) excludes.add(value);
            }
        }
        return new SurefireConfig(present, excludes);
    }

    /**
     * EVERY {@code <exclude>} element in a pom, whatever plugin it
     * belongs to. Used only by the test that proves the reader is
     * scoped — never by the gate itself.
     */
    private static List<String> allExcludeElements(Path pom) throws Exception {
        Element root = parse(pom);
        List<String> out = new ArrayList<>();
        NodeList found = root.getElementsByTagName("exclude");
        for (int i = 0; i < found.getLength(); i++) {
            String value = found.item(i).getTextContent().trim();
            if (!value.isEmpty()) out.add(value);
        }
        return out;
    }

    private static Element parse(Path pom) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        // the pom declares a default namespace; a namespace-aware parse
        // would make getElementsByTagName("plugin") find nothing
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new ErrorHandler() {
            @Override public void warning(SAXParseException e) { }
            @Override public void error(SAXParseException e) throws SAXException { throw e; }
            @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
        });
        Document doc = builder.parse(pom.toFile());
        return doc.getDocumentElement();
    }

    private static Element firstChild(Element parent, String name) {
        for (int i = 0; i < parent.getChildNodes().getLength(); i++) {
            var node = parent.getChildNodes().item(i);
            if (node instanceof Element element && name.equals(element.getTagName())) {
                return element;
            }
        }
        return null;
    }

    private static String childText(Element parent, String name) {
        Element child = firstChild(parent, name);
        return child == null ? null : child.getTextContent().trim();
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
