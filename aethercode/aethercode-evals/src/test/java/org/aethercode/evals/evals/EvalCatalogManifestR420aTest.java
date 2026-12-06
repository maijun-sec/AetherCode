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

package org.aethercode.evals.evals;

import org.aethercode.core.eval.EvalCategories;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420a: THE EVAL CORPUS MANIFEST MUST MATCH THE CORPUS.
 *
 * <p>★ WHY A GATE AND NOT A COMMENT ★ the manifest
 * ({@code src/main/resources/evals/catalog.json}) is a CLAIM about the
 * repository: "these evals exist, and here is the class that runs each
 * one". A claim that nobody checks rots. So this gate checks the claim in
 * BOTH directions:</p>
 *
 * <ul>
 *   <li>every {@code runner} in the manifest is a class that really
 *       exists — a manifest naming a class nobody wrote would send a
 *       reader looking for a file that is not there;</li>
 *   <li>every capability test class in the tree is in the manifest — an
 *       eval the manifest forgot is an eval the CLI cannot tell anybody
 *       about, which is the same hole the stub had.</li>
 * </ul>
 *
 * <p>★ AND THE MODULE MUST NOT CARRY A SECOND CATEGORY CATALOG ★ the
 * eval module used to read its own {@code categories.json} while the
 * daemon's catalog lived in core. R419w had already collapsed three
 * copies of that list into one; the copy in the eval module survived
 * because it sat in another module — and it shipped only under
 * {@code src/test/resources}, so in a production jar the class that
 * read it threw. So: no {@code categories.json} may exist under this
 * module's resources, and {@link Radar} may not read a classpath
 * resource for its axes.</p>
 */
class EvalCatalogManifestR420aTest {

    /** the module directory — surefire runs with the module as cwd. */
    private static Path moduleRoot() {
        String basedir = System.getProperty("basedir");
        return basedir != null ? Path.of(basedir) : Path.of("").toAbsolutePath();
    }

    @Test
    void manifestIsNotEmpty() {
        assertFalse(EvalCatalog.all().isEmpty(),
                "the corpus manifest must list the evals that exist");
        assertFalse(EvalCatalog.kinds().isEmpty());
    }

    @Test
    void everyRunnerInTheManifestIsARealClass() {
        for (EvalCatalog.Entry e : EvalCatalog.all()) {
            Class<?> found = null;
            try {
                found = Class.forName(e.runner());
            } catch (ClassNotFoundException ex) {
                // fall through to the assertion below
            }
            assertNotNull(found,
                    "the manifest names a class that does not exist: " + e.id()
                            + " -> " + e.runner());
        }
    }

    @Test
    void everyCategoryInTheManifestExistsInTheOneCatalog() {
        for (EvalCatalog.Entry e : EvalCatalog.all()) {
            for (String category : e.categories()) {
                assertNotNull(EvalCategories.byId(category),
                        "the manifest claims category " + category + " for " + e.id()
                                + ", and core.eval.EvalCategories does not have it");
            }
        }
    }

    @Test
    void everyCapabilityTestClassIsInTheManifest() {
        Path capabilityDir = moduleRoot()
                .resolve("src/test/java/org/aethercode/evals/capability");
        assertTrue(Files.isDirectory(capabilityDir),
                "the capability suite must live at " + capabilityDir);
        Set<String> declared = new LinkedHashSet<>();
        for (EvalCatalog.Entry e : EvalCatalog.all()) {
            declared.add(e.runner());
        }
        List<String> missing = new ArrayList<>();
        for (Path file : javaFiles(capabilityDir)) {
            String className = "org.aethercode.evals.capability."
                    + capabilityDir.relativize(file).toString()
                    .replace(java.io.File.separatorChar, '.')
                    .replaceAll("\\.java$", "");
            if (!declared.contains(className)) {
                missing.add(className);
            }
        }
        assertTrue(missing.isEmpty(),
                "these capability tests are not in the corpus manifest: " + missing);
    }

    @Test
    void theModuleShipsNoSecondCategoryCatalog() {
        List<Path> found = new ArrayList<>();
        for (String resources : List.of("src/main/resources", "src/test/resources")) {
            Path dir = moduleRoot().resolve(resources);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            for (Path file : allFiles(dir)) {
                if ("categories.json".equals(file.getFileName().toString())) {
                    found.add(file);
                }
            }
        }
        assertTrue(found.isEmpty(),
                "the eval module must not carry its own category catalog — "
                        + "core.eval.EvalCategories is the ONE: " + found);
    }

    @Test
    void radarReadsItsAxesFromTheCatalogNotFromAFile() {
        // The axes come from a compile-time list now, so there is no
        // resource to load — and therefore no static initializer that can
        // throw when the file is not on the classpath.
        String source = readSource(moduleRoot()
                .resolve("src/main/java/org/aethercode/evals/evals/Radar.java"));
        assertFalse(source.contains("getResourceAsStream"),
                "Radar must not read a classpath resource for its axes: " + source);
        assertTrue(source.contains("EvalCategories"),
                "Radar's axes must come from core.eval.EvalCategories");
    }

    @Test
    void theDiscoveryInterfacesAnswer() {
        // The reverse invariant: a discovery interface that answers "there
        // is nothing" is the defect this round closed, so it must not come
        // back.
        assertFalse(Cli.loadCategories().isEmpty(), "the category list must not be empty");
        assertFalse(Cli.listKnownModels().isEmpty(), "the model catalogue must not be empty");
        assertFalse(Cli.listKnownEvals().isEmpty(), "the eval corpus must not be empty");
        assertFalse(Cli.listKnownCategories().isEmpty());
    }

    @Test
    void theModelCatalogueIsTheDaemonsRegistry() {
        // Not "some" models: the ones the daemon would accept. The rows
        // come from core.providers.ProviderRegistry, so a provider the
        // daemon knows must show up here.
        List<String> specs = Cli.listKnownModels().stream()
                .map(m -> String.valueOf(m.get("spec")))
                .toList();
        assertTrue(specs.stream().anyMatch(s -> s.startsWith("minmax:")),
                "the bundled default provider must be listed: " + specs);
        assertTrue(specs.stream().anyMatch(s -> s.contains(":")),
                "a spec is provider:model: " + specs);
    }

    @Test
    void theEvalCorpusCoversEveryCapabilityArea() {
        // The corpus must actually cover the capability areas: a manifest
        // with 18 entries that all point at the same class would satisfy
        // the "runner exists" check and still be a lie.
        Set<String> areas = new LinkedHashSet<>();
        for (EvalCatalog.Entry e : EvalCatalog.byKind("capability")) {
            areas.add(e.runner());
        }
        assertTrue(areas.size() >= 10,
                "the capability corpus must cover the areas, not one class: " + areas);
    }

    @Test
    void theLauncherHasTheSignatureTheJvmAccepts() throws Exception {
        // ★ THE JVM ONLY ACCEPTS `public static void main(String[])` ★
        // the CLI's own main returns an int on purpose (the tests need
        // the exit code), so the jar launches a separate launcher. When
        // the jar's Main-Class pointed straight at Cli, `java -jar`
        // answered "找不到主类" and exited 1 — which reads like a broken
        // build rather than a wrong entry point. This test is what
        // makes that mistake a red build instead of a runtime surprise.
        java.lang.reflect.Method m =
                CliLauncher.class.getMethod("main", String[].class);
        assertTrue(java.lang.reflect.Modifier.isPublic(m.getModifiers()),
                "main must be public");
        assertTrue(java.lang.reflect.Modifier.isStatic(m.getModifiers()),
                "main must be static");
        assertEquals(void.class, m.getReturnType(),
                "the JVM launcher refuses a main that returns something else");
        // and the CLI's own entry point keeps the exit code for the tests
        assertEquals(int.class, Cli.class.getMethod("main", String[].class).getReturnType(),
                "the CLI's main returns the exit code the launcher forwards");
    }

    private static String readSource(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("cannot read " + path, e);
        }
    }

    private static List<Path> javaFiles(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .toList();
        } catch (IOException e) {
            throw new AssertionError("cannot scan " + root, e);
        }
    }

    private static List<Path> allFiles(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            throw new AssertionError("cannot scan " + root, e);
        }
    }
}
