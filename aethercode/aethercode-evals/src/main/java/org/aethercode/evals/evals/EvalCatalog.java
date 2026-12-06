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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R420a: THE EVAL CORPUS MANIFEST — the one list of "which evals exist".
 *
 * <p>★ WHY THIS EXISTS ★ the eval CLI's {@code list evals} used to be a
 * stub that returned an empty list, and its javadoc said the Python port
 * had "no equivalent walker" — so the command answered "there are no
 * evals" while the repository held
 * {@code aethercode-evals}'s whole capability suite, four benchmark
 * adapters and two Harbor adapters. An empty list is not "we found
 * none"; it is "we did not look". The reader could not tell the two
 * apart, which is the same failure shape R419z had to fix on the
 * metrics side.</p>
 *
 * <p>★ WHY A MANIFEST AND NOT A SCAN ★ the corpus lives in two places
 * with two different scopes: the capability suite is JUnit code under
 * {@code src/test/java} (so it is NOT in the shipped jar), while the
 * benchmark and Harbor adapters are production code under
 * {@code src/main/java}. A runtime scan therefore finds one half and
 * misses the other half, depending on how the CLI was launched — and
 * "the list depends on how you started it" is not a list. The manifest
 * is shipped with the module, so it is the same everywhere.</p>
 *
 * <p>★ WHY THE MANIFEST CANNOT ROT ★ it names classes that must exist,
 * and {@code EvalCatalogManifestR420aTest} checks both directions:
 * every {@code runner} in the manifest is a real class, and every
 * capability test class in the tree is in the manifest. A manifest that
 * lists a class nobody wrote, or that forgets one, turns the gate red
 * — the manifest is a claim about the corpus, and the gate is what
 * makes the claim checkable.</p>
 *
 * <p>★ THE CATEGORY COLUMN ★ an eval may cover several capability
 * categories ({@code CostSafetyRobustnessTest} covers cost, safety and
 * robustness), so the column is a list and it is allowed to be empty —
 * an eval that is not tied to a capability category says so instead of
 * being given a wrong one. Every non-empty id in it must exist in
 * {@code core.eval.EvalCategories}, which is the ONE catalog (R419w).</p>
 */
public final class EvalCatalog {

    /** Where the manifest ships on the classpath. */
    public static final String RESOURCE = "/evals/catalog.json";

    /**
     * One eval in the corpus.
     *
     * @param id         stable identifier ("capability.planning")
     * @param kind       what kind of eval it is ("capability",
     *                   "benchmark", "harbor")
     * @param categories the capability categories it covers; may be
     *                   empty, meaning "not tied to a category"
     * @param name       human-readable name
     * @param runner     the fully-qualified class that runs it
     * @param scope      "main" (in the shipped jar) or "test" (only in
     *                   the test tree)
     */
    public record Entry(
            String id,
            String kind,
            List<String> categories,
            String name,
            String runner,
            String scope) {

        public Entry {
            categories = categories == null ? List.of() : List.copyOf(categories);
            scope = (scope == null || scope.isBlank()) ? "main" : scope;
        }

        /** whether this eval is tied to at least one capability category. */
        public boolean categorised() {
            return !categories.isEmpty();
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final List<Entry> ALL = load();

    private EvalCatalog() {
    }

    /** every eval in the corpus, in manifest order. */
    public static List<Entry> all() {
        return ALL;
    }

    /** the evals of one kind ("capability", "benchmark", "harbor"). */
    public static List<Entry> byKind(String kind) {
        if (kind == null || kind.isBlank()) {
            return ALL;
        }
        return ALL.stream().filter(e -> kind.equals(e.kind())).toList();
    }

    /** the evals that cover one capability category. */
    public static List<Entry> byCategory(String category) {
        if (category == null || category.isBlank()) {
            return ALL;
        }
        return ALL.stream().filter(e -> e.categories().contains(category)).toList();
    }

    /** the kinds present in the corpus, in first-seen order. */
    public static Set<String> kinds() {
        Set<String> out = new LinkedHashSet<>();
        for (Entry e : ALL) {
            out.add(e.kind());
        }
        return out;
    }

    /** every capability category any eval in the corpus claims. */
    public static Set<String> coveredCategories() {
        Set<String> out = new LinkedHashSet<>();
        for (Entry e : ALL) {
            out.addAll(e.categories());
        }
        return out;
    }

    /**
     * Read the manifest.
     *
     * <p>★ A MISSING MANIFEST IS A PACKAGING ERROR, NOT AN EMPTY
     * CORPUS ★ the manifest ships inside this module, so a missing one
     * means the jar was built wrong. Returning an empty list here would
     * turn that into "this repository has no evals", which is exactly
     * the lie this class exists to remove. So it throws, loudly, with
     * the path it looked for.</p>
     */
    private static List<Entry> load() {
        try (InputStream in = EvalCatalog.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(
                        "eval catalog manifest not found on the classpath: " + RESOURCE);
            }
            Map<String, Object> root =
                    MAPPER.readValue(in, new TypeReference<Map<String, Object>>() {});
            Object raw = root == null ? null : root.get("evals");
            if (!(raw instanceof List<?> items)) {
                throw new IllegalStateException(
                        "eval catalog manifest has no `evals` array: " + RESOURCE);
            }
            List<Entry> out = new ArrayList<>(items.size());
            Set<String> seen = new LinkedHashSet<>();
            for (Object item : items) {
                if (!(item instanceof Map<?, ?> m)) {
                    continue;
                }
                Entry e = new Entry(
                        str(m.get("id")),
                        str(m.get("kind")),
                        strList(m.get("categories")),
                        str(m.get("name")),
                        str(m.get("runner")),
                        str(m.get("scope")));
                if (e.id().isBlank()) {
                    throw new IllegalStateException(
                            "eval catalog manifest has an entry without an id: " + m);
                }
                if (!seen.add(e.id())) {
                    throw new IllegalStateException(
                            "eval catalog manifest has a duplicate id: " + e.id());
                }
                if (e.runner().isBlank()) {
                    throw new IllegalStateException(
                            "eval catalog entry has no runner: " + e.id());
                }
                out.add(e);
            }
            if (out.isEmpty()) {
                throw new IllegalStateException(
                        "eval catalog manifest lists no evals: " + RESOURCE);
            }
            return List.copyOf(out);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "cannot read the eval catalog manifest " + RESOURCE + ": " + e.getMessage(), e);
        }
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static List<String> strList(Object o) {
        if (!(o instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null) {
                out.add(item.toString());
            }
        }
        return out;
    }
}
