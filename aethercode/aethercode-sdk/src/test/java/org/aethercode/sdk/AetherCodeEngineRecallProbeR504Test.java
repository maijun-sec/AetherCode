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

package org.aethercode.sdk;

import org.aethercode.memory.MemoryRecallGauge;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R504: {@code AetherCodeEngine.probeMemoryRecall} -- the gauge that
 * measures the retrieval path that ACTUALLY RUNS.
 *
 * <p>★ WHY THE CASE NAMES AN ID THAT CANNOT EXIST ★ the probe reads the
 * real memory dirs, so the pool depends on the machine the test runs on.
 * A case whose relevant id does not exist therefore scores 0 whatever
 * the pool holds -- which is exactly what makes the assertion
 * environment-independent.  The pool's SIZE is deliberately not
 * asserted: it is a fact about the machine, not about the code.
 *
 * <p>★ WHAT IS PINNED ★ the reply is the measurement (not a stub), the
 * numbers are the gauge's, and the per-case entry says which ranking
 * produced it -- a reader must be able to tell WHICH retrieval the
 * number describes.
 */
class AetherCodeEngineRecallProbeR504Test {

    private AetherCodeEngine engineFor() {
        return AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
    }

    @Test
    void theProbeAnswersAMeasurement() {
        AetherCodeEngine engine = engineFor();

        Map<String, Object> r = engine.probeMemoryRecall(
                List.of(new MemoryRecallGauge.Case(
                        "case-1", "a query about the gate", List.of("__no_such_memory__"))),
                5);

        assertThat(r.get("ok")).isEqualTo(true);
        assertThat(r.get("k")).isEqualTo(5);
        assertThat(r.get("cases")).isEqualTo(1);
        assertThat(r.get("poolSize")).isInstanceOf(Number.class);
    }

    @Test
    void theReplySaysWhichRankingProducedTheNumber() {
        AetherCodeEngine engine = engineFor();

        Map<String, Object> r = engine.probeMemoryRecall(
                List.of(new MemoryRecallGauge.Case(
                        "case-1", "q", List.of("__no_such_memory__"))),
                3);

        // The bandit may sample an arm for a real turn; the gauge
        // measures the INCUMBENT, and the reply has to say so.
        assertThat(r.get("ranking")).isEqualTo("unified-deterministic");
        assertThat(r.get("k")).isEqualTo(3);
    }

    @Test
    void aCaseThatNamesNothingThatExistsScoresZero() {
        AetherCodeEngine engine = engineFor();

        Map<String, Object> r = engine.probeMemoryRecall(
                List.of(new MemoryRecallGauge.Case(
                        "case-1", "q", List.of("__no_such_memory__"))),
                5);

        assertThat(r.get("macroRecall")).isEqualTo(0.0);
        assertThat(r.get("macroNdcg")).isEqualTo(0.0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> perCase = (List<Map<String, Object>>) r.get("perCase");
        assertThat(perCase).hasSize(1);
        assertThat(perCase.get(0).get("hits")).isEqualTo(0);
        assertThat(perCase.get(0).get("relevant")).isEqualTo(1);
        assertThat(perCase.get(0).get("recall")).isEqualTo(0.0);
    }

    @Test
    void aCaseWithoutGroundTruthIsRejected() {
        AetherCodeEngine engine = engineFor();

        Map<String, Object> r = engine.probeMemoryRecall(
                List.of(new MemoryRecallGauge.Case("case-1", "q", List.of())), 5);

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("ground truth");
    }

    @Test
    void theProbeDoesNotTouchTheSurfacedSet() {
        AetherCodeEngine engine = engineFor();
        int before = engine.appState().surfacedMemories().size();

        engine.probeMemoryRecall(
                List.of(new MemoryRecallGauge.Case(
                        "case-1", "q", List.of("__no_such_memory__"))), 5);

        // The probe measures; it does not consume.  A gauge that marked
        // the memories as surfaced would change what the model sees
        // next turn.
        assertThat(engine.appState().surfacedMemories().size()).isEqualTo(before);
    }
}
