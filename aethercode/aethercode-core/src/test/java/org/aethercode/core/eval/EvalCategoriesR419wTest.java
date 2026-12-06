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

package org.aethercode.core.eval;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419w: THE CATEGORY CATALOG — one list, and the gate that keeps
 * it one list.
 *
 * <p>★ THE DEFECT ★ the catalog lived in three places with three
 * sets of numbers: the aggregator's weight map (the numbers the
 * score is computed from), the protocol layer's advertised list,
 * and the desktop panel's own weights and floors — the last one
 * with a **different number for every category**, and its weights
 * did not even sum to 1 (they summed to 0.96). A fourth copy hid
 * inside {@link ScoreAggregator}: the accuracy gate carried its own
 * inline weight array and its own inline list of category ids, one
 * line away from the map it was supposed to be reading.
 *
 * <p>⇒ All of them read {@link EvalCategories} now, and the
 * uniqueness is pinned by an **inverted invariant**: the protocol
 * and the desktop must not grow a table of their own.
 */
class EvalCategoriesR419wTest {

    @Test
    void theCatalogIsWellFormed() {
        List<EvalCategories.Category> all = EvalCategories.all();
        assertThat(all).as("the catalog must not be empty").isNotEmpty();

        // ★ ids are unique ★ two categories with one id would make
        // every lookup "which one?"
        Set<String> ids = all.stream().map(EvalCategories.Category::id).collect(Collectors.toSet());
        assertThat(ids).as("category ids must be unique").hasSameSizeAs(all);

        // ★ the weights sum to 1 ★ the total score is a weighted
        // average, so the weights must be a distribution. (The
        // desktop's copy summed to 0.96 — it was not one.)
        double sum = all.stream().mapToDouble(EvalCategories.Category::weight).sum();
        assertThat(sum).as("the category weights must sum to 1.0").isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));

        // ★ every category names its gate ★ a client that groups
        // the categories itself invents a gate.
        for (var c : all) {
            assertThat(c.gate())
                    .as("category %s must declare its gate", c.id())
                    .isIn(EvalCategories.Category.GATE_ACCURACY, EvalCategories.Category.GATE_SAFETY,
                            EvalCategories.Category.GATE_COST, EvalCategories.Category.GATE_NONE);
            assertThat(c.hardFloor()).as("category %s must have a floor", c.id()).isGreaterThan(0.0);
        }
    }

    @Test
    void theAccuracyGateCoversTheCapabilityCategoriesOnly() {
        Set<String> accuracy = EvalCategories.accuracyCategories().stream()
                .map(EvalCategories.Category::id).collect(Collectors.toSet());
        // the framework's accuracy gate covers A1-A7 and A10; A8 is
        // safety and A9 is cost, and they are measured separately.
        assertThat(accuracy)
                .isEqualTo(Set.of("A1", "A2", "A3", "A4", "A5", "A6", "A7", "A10"));
        assertThat(EvalCategories.byId("A8").gate()).isEqualTo(EvalCategories.Category.GATE_SAFETY);
        assertThat(EvalCategories.byId("A9").gate()).isEqualTo(EvalCategories.Category.GATE_COST);
    }

    @Test
    void theWeightedCategoriesAreTheOnesThatCarryTheScore() {
        // R420a: "the categories the score is computed from" — the
        // weighted ones. A11-A14 are declared and measured but carry
        // weight 0, so a chart of them would have four axes that cannot
        // move the total.
        List<EvalCategories.Category> weighted = EvalCategories.weightedCategories();
        assertThat(weighted).as("there must be weighted categories").isNotEmpty();
        assertThat(weighted).allSatisfy(c ->
                assertThat(c.weight()).as("category %s is weighted", c.id()).isGreaterThan(0.0));
        Set<String> weightedIds = weighted.stream()
                .map(EvalCategories.Category::id).collect(Collectors.toSet());
        assertThat(weightedIds)
                .as("the weighted categories are A1-A10")
                .isEqualTo(Set.of("A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8", "A9", "A10"));
        // ★ the weighted set is NOT the accuracy set ★ A8 and A9 carry
        // weight but feed their own gates. Two questions, two lists.
        assertThat(weightedIds).isNotEqualTo(
                EvalCategories.accuracyCategories().stream()
                        .map(EvalCategories.Category::id).collect(Collectors.toSet()));
    }

    @Test
    void theAggregatorReadsTheCatalog() {
        // ★ ONE SOURCE ★ the aggregator's public weight map IS the
        // catalog's map — not a second map that happens to agree.
        assertThat(ScoreAggregator.CATEGORY_WEIGHTS)
                .isEqualTo(EvalCategories.weightMap());
        assertThat(ScoreAggregator.CATEGORY_WEIGHTS.get("A1")).isEqualTo(0.10);
        assertThat(ScoreAggregator.CATEGORY_WEIGHTS.get("A8")).isEqualTo(0.15);
    }

    @Test
    void theAccuracyGateIsComputedFromTheCatalogsWeights() {
        // ★ the aggregator used to carry its own inline weight
        // array ★ so this pins that the number it produces comes
        // from the catalog: A1 (weight 0.10) scores 1.0 and A2
        // (weight 0.12) scores 0.0 — the weighted average is
        // 0.10/0.22 = 0.4545…, NOT the plain average (0.5). A
        // formula that ignored the weights would answer 0.5.
        var a1 = new EvalResult("A1.only", 0, "", List.of(), 0.1, 0, 0, 10,
                null, Map.of(), 1.0, true);
        var a2 = new EvalResult("A2.only", 0, "", List.of(), 0.1, 0, 0, 10,
                null, Map.of(), 0.0, false);
        var report = new ScoreAggregator().aggregate(List.of(a1, a2), Map.of());
        assertThat(report.accuracyScore)
                .as("the accuracy gate must weight by the catalog")
                .isCloseTo(0.10 / 0.22, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(report.accuracyScore)
                .as("a plain average would be 0.5")
                .isNotCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(report.deploymentGate.accuracyOk)
                .as("0.4545 is below the 0.75 floor")
                .isFalse();
    }

    @Test
    void noOtherModuleMayKeepItsOwnCategoryTable() throws IOException {
        // ★ THE INVERTED INVARIANT ★ pin "the catalog is here" and a
        // second copy can still appear next to it; pin "no second
        // copy" and the defect itself is caught. The shapes are
        // matched loosely (id followed by a number / the old helper
        // call) so a RENAME does not turn this red, but a new table
        // does.
        Path protocol = Path.of("..", "aethercode-protocol", "src", "main", "java",
                "org", "aethercode", "protocol", "methods", "AetherCodeMethods.java");
        Path desktop = Path.of("..", "..", "aethercode-desktop", "src", "components", "EvalPanel.tsx");

        assertThat(Files.exists(protocol)).as("the protocol source must be there").isTrue();
        String protocolSrc = Files.readString(protocol, StandardCharsets.UTF_8);
        assertThat(protocolSrc)
                .as("the protocol layer grew its own category table — the catalog is "
                        + "in core.eval.EvalCategories, one list")
                .doesNotContain("cat(\"A");
        assertThat(protocolSrc)
                .as("the protocol layer grew its own category table (id + weight)")
                .doesNotMatch("(?s)\"A\\d+\"\\s*,\\s*0\\.\\d");

        assertThat(Files.exists(desktop)).as("the desktop panel must be there").isTrue();
        String desktopSrc = Files.readString(desktop, StandardCharsets.UTF_8);
        assertThat(desktopSrc)
                .as("the desktop grew its own weights table")
                .doesNotContain("CATEGORY_WEIGHTS");
        assertThat(desktopSrc)
                .as("the desktop grew its own floors table")
                .doesNotContain("const FLOORS");
        assertThat(desktopSrc)
                .as("the desktop grew its own category table (id + weight)")
                .doesNotMatch("(?s)\"A\\d+\"\\s*:\\s*0\\.\\d");
    }
}
