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

package org.aethercode.evals.evals;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.eval.EvalCategories;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Radar chart generation for eval results.
 *
 * <p>The Python source renders polar (spider) charts where each axis
 * represents an eval category and the radial position encodes the score
 * ({@code 0-1} correctness). The Java port preserves the data model
 * ({@link ModelResult}, theme colors, label tables) and the input/output
 * helpers ({@link #loadResultsFromSummary(Path)}, {@link #toyData()}). The
 * actual chart rendering, which depends on {@code matplotlib} in the
 * Python source, is left as a thin layout that callers can back with any
 * plotting library (JFreeChart, etc.) -- no plotting library is added
 * to keep the deepagents-evals dependency surface aligned with the
 * Python port.</p>
 *
 * <p>Java 21 port of {@code deepagents_evals.radar}.</p>
 *
 * <p>★ R420a: THE AXES COME FROM THE ONE CATALOG ★ this class used to
 * read its own {@code categories.json} — a SECOND list of evaluation
 * categories, living in the eval module while the daemon's catalog
 * ({@code core.eval.EvalCategories}) lived in core. R419w had already
 * collapsed three copies of that list into one; this one survived
 * because it sat in a different module, and because the file it read
 * shipped only under {@code src/test/resources} — so in a production
 * jar the static initializer threw, and every command that touched it
 * died with an {@code ExceptionInInitializerError}. Two copies of a
 * catalog do not agree for long, and a missing copy does not fail
 * quietly.</p>
 *
 * <p>⇒ The axes are now {@link EvalCategories}: the same catalog the
 * score is computed from, the same one the protocol layer publishes,
 * and the same one the desktop panel renders. There is no file to lose
 * and nothing to load, so there is no initializer that can throw. The
 * upstream Python suite's own axis names are gone with the file: they
 * described a suite this repository does not contain, and nothing here
 * read them.</p>
 */
public final class Radar {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** every capability category id, in id order. */
    private static final List<String> ALL_CATEGORIES = EvalCategories.all().stream()
            .map(EvalCategories.Category::id)
            .toList();

    /**
     * the categories the radar charts by default: the ones that CARRY
     * the score. A11-A14 are declared and measured but carry weight 0,
     * so they would add four axes that cannot move the total.
     */
    private static final List<String> EVAL_CATEGORIES = EvalCategories.weightedCategories().stream()
            .map(EvalCategories.Category::id)
            .toList();

    /** category id -> display name. */
    private static final Map<String, String> CATEGORY_LABELS = buildLabels();

    private static Map<String, String> buildLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (EvalCategories.Category c : EvalCategories.all()) {
            labels.put(c.id(), c.name());
        }
        return Collections.unmodifiableMap(labels);
    }

    /** Color scheme for a radar chart. */
    public record Theme(
            String bg,
            String grid,
            String label,
            String tick,
            double watermarkAlpha,
            double fillAlpha,
            double pillAlpha,
            List<String> colors) {}

    /** Eval scores for a single model across categories. */
    public record ModelResult(
            /** Model identifier (e.g. {@code anthropic:claude-sonnet-4-6}). */
            String model,
            /** Mapping of category name to correctness score in {@code [0, 1]}. */
            Map<String, Double> scores) {

        public ModelResult {
            scores = scores == null ? Map.of() : Map.copyOf(scores);
        }
    }

    /** Pre-computed layout: one slot per category, plus the score. */
    public record RadarLayout(
            String title,
            String theme,
            List<String> categoryLabels,
            List<String> categories,
            List<Double> angles,
            List<SeriesLayout> series) {

        public record SeriesLayout(String model, List<Double> values, String color) {}
    }

    /** Light theme colors. */
    public static final Theme LIGHT = new Theme(
            "#f8f9fa",
            "#d5d8dc",
            "#2c3e50",
            "#7f8c8d",
            0.6,
            0.08,
            0.85,
            List.of(
                    "#1b4f72", // navy
                    "#b03a2e", // burgundy
                    "#1e8449", // forest
                    "#6c3483", // plum
                    "#ca6f1e", // amber
                    "#148f77", // teal
                    "#a04000", // rust
                    "#2e4053" // slate
                    ));

    /** Dark theme colors. */
    public static final Theme DARK = new Theme(
            "#0d1117",
            "#30363d",
            "#c9d1d9",
            "#8b949e",
            0.45,
            0.12,
            0.92,
            List.of(
                    "#58a6ff", // blue
                    "#f97583", // coral
                    "#56d364", // green
                    "#d2a8ff", // lavender
                    "#f0883e", // orange
                    "#39d2c0", // teal
                    "#ff7eb6", // pink
                    "#e3b341" // gold
                    ));

    /** Supported chart themes, derived from the internal theme registry. */
    public static final List<String> THEMES = List.of("light", "dark");

    private static final Map<String, Theme> THEME_REGISTRY = Map.of("light", LIGHT, "dark", DARK);

    private Radar() {}

    /** All eval category names, including unit tests that don't appear on radar charts. */
    public static List<String> allCategories() {
        return ALL_CATEGORIES;
    }

    /** Radar-eligible eval category names, in axis order. */
    public static List<String> evalCategories() {
        return EVAL_CATEGORIES;
    }

    /** Human-friendly display labels for radar chart axes, keyed by category name. */
    public static Map<String, String> categoryLabels() {
        return CATEGORY_LABELS;
    }

    /** Resolve a theme by name; falls back to {@link #LIGHT} for unknown values. */
    public static Theme theme(String name) {
        if (name == null) {
            return LIGHT;
        }
        return THEME_REGISTRY.getOrDefault(name, LIGHT);
    }

    /**
     * Build the layout for a radar chart comparing models across eval categories.
     *
     * <p>This is the data-only analogue of the Python {@code generate_radar}.
     * The actual rendering (matplotlib in the Python port) is left to the
     * caller; this method returns the per-axis angle / per-series value
     * pairs and the color for each series so any plotting backend can draw
     * the figure.</p>
     */
    public static RadarLayout generateRadar(
            List<ModelResult> results,
            List<String> categories,
            String title,
            String themeName) {
        Theme t = theme(themeName);
        List<String> cats = categories == null || categories.isEmpty() ? EVAL_CATEGORIES : categories;
        int n = cats.size();
        List<Double> angles = new ArrayList<>(n + 1);
        for (int i = 0; i < n; i++) {
            angles.add(i * 2.0 * Math.PI / n);
        }
        angles.add(angles.get(0)); // close the polygon

        List<String> labels = new ArrayList<>(cats.size());
        for (String c : cats) {
            labels.add(CATEGORY_LABELS.getOrDefault(c, c));
        }

        List<RadarLayout.SeriesLayout> series = new ArrayList<>();
        for (int idx = 0; idx < results.size(); idx++) {
            ModelResult r = results.get(idx);
            String color = t.colors().get(idx % t.colors().size());
            List<Double> values = new ArrayList<>(cats.size() + 1);
            for (String c : cats) {
                // ★ R420a: A CATEGORY THE RUN NEVER COVERED IS NOT A
                // ZERO ★ the summary simply has no score for it, and
                // 0.0 there says "this category scored zero" — a claim
                // about the agent, when the truth is about the
                // coverage. A null entry means "not measured", and the
                // chart draws a gap instead of a point at the centre.
                values.add(r.scores().get(c));
            }
            values.add(values.get(0));
            series.add(new RadarLayout.SeriesLayout(r.model(), values, color));
        }

        return new RadarLayout(
                title == null ? "Eval Results" : title,
                themeName == null ? "light" : themeName,
                labels,
                cats,
                angles,
                series);
    }

    /** Convenience overload using {@code evalCategories()}, default title and light theme. */
    public static RadarLayout generateRadar(List<ModelResult> results) {
        return generateRadar(results, null, "Eval Results", "light");
    }

    /**
     * Load model results from an {@code evals_summary.json} file.
     *
     * <p>The summary file is a JSON array of objects. Each object must have
     * a {@code category_scores} dict mapping category names to
     * {@code [0, 1]} correctness floats. The {@code model} key defaults to
     * {@code "unknown"} if absent.</p>
     */
    public static List<ModelResult> loadResultsFromSummary(Path path) throws IOException {
        List<Map<String, Object>> entries =
                MAPPER.readValue(Files.newInputStream(path), new TypeReference<List<Map<String, Object>>>() {});
        List<ModelResult> out = new ArrayList<>(entries.size());
        for (Map<String, Object> entry : entries) {
            String model = String.valueOf(entry.getOrDefault("model", "unknown"));
            Object scoresObj = entry.get("category_scores");
            if (!(scoresObj instanceof Map<?, ?> rawScores)) {
                throw new IllegalArgumentException(
                        "entry for " + model + " missing `category_scores`");
            }
            Map<String, Double> scores = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : rawScores.entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                if (!(e.getValue() instanceof Number n)) {
                    throw new IllegalArgumentException(
                            "score for " + e.getKey() + " on " + model + " is not numeric: "
                                    + e.getValue());
                }
                scores.put(e.getKey().toString(), n.doubleValue());
            }
            out.add(new ModelResult(model, scores));
        }
        return out;
    }

    /**
     * Generate toy eval data for experimentation.
     *
     * <p>★ R420a: THE TOY DATA COVERS THE CANONICAL AXES ★ it used to
     * be a hand-written table on the upstream Python suite's axis names
     * — a second copy of the category list, in a third place (a data
     * literal). Now the axes come from
     * {@link EvalCategories#weightedCategories()} and the scores are a
     * fixed ladder, so the toy data cannot drift away from the catalog
     * it is supposed to illustrate. Fixed, not random: a chart you
     * cannot reproduce is not a chart you can compare.</p>
     */
    public static List<ModelResult> toyData() {
        List<String> cats = EVAL_CATEGORIES;
        String[] models = {
                "anthropic:claude-sonnet-4-6",
                "openai:gpt-5.4",
                "google_genai:gemini-2.5-pro",
                "anthropic:claude-opus-4-6"
        };
        List<ModelResult> out = new ArrayList<>(models.length);
        for (int m = 0; m < models.length; m++) {
            Map<String, Double> scores = new LinkedHashMap<>();
            for (int c = 0; c < cats.size(); c++) {
                double v = 0.92 - 0.03 * m - 0.01 * c;
                scores.put(cats.get(c), Math.max(0.0, Math.min(1.0, v)));
            }
            out.add(new ModelResult(models[m], scores));
        }
        return out;
    }

    /**
     * Convert a model identifier into a filesystem-safe filename stem.
     *
     * <p>Replaces colons, slashes, and spaces with hyphens, then strips
     * leading / trailing hyphens.</p>
     */
    public static String safeFilename(String model) {
        if (model == null) {
            return "unknown";
        }
        String safe = model.replace(':', '-').replace('/', '-').replace(' ', '-');
        String trimmed = safe;
        while (trimmed.startsWith("-")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("-")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? "unknown" : trimmed;
    }

    /**
     * Shorten {@code provider:model-name-version} to a readable label.
     */
    public static String shortModelName(String model) {
        if (model == null) {
            return "";
        }
        int maxLen = 30;
        String name = model;
        int colon = name.indexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        if (name.length() > maxLen) {
            name = name.substring(0, maxLen - 3) + "...";
        }
        return name;
    }
}
