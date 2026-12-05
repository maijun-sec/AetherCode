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

package org.aethercode.memory;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419t: the ORDER of the memories the model sees must be a property of
 * the memories, not of a random number.
 *
 * <h2>★ WHAT WAS BROKEN ★</h2>
 * <p>{@code MemoryRanker.rank} broke ties on the candidate id. The id of
 * a structured entry is a <b>random UUID</b> ({@code FileBackedMemory.add}
 * mints one), and the id of a topic file is its path. So two equally
 * scored memories were ordered by comparing a path with a random string
 * — a coin flip that flips again for every new memory. The prompt the
 * model saw could change its order from one run to the next with nothing
 * in the memories having changed.
 *
 * <p>There was a second door to the same bad outcome: a topic file whose
 * text could not be read (a transient lock on Windows, a vanished path)
 * was scored as "no relevance, no importance" — the <b>worst</b>
 * candidate in the pool — and a read that failed was swallowed
 * silently, so it looked like an empty file. A technicality then decided
 * which memory the model saw first.
 *
 * <h2>★ THE TWO FIXES THIS PINS ★</h2>
 * <ol>
 *   <li>ties break on the TITLE (and the sort is stable), never on a
 *       random id;</li>
 *   <li>an unreadable text is UNKNOWN (imputed with the mean), not
 *       zero — and the failure is logged instead of swallowed.</li>
 * </ol>
 */
class MemoryRankerOrderR419tTest {

    private static MemoryRanker.Candidate file(String id, String title, String text,
                                                Instant stamp, Double importance) {
        return new MemoryRanker.Candidate(
                MemoryRanker.Kind.FILE, id, "user", title, text, stamp, importance, text,
                // a topic file has NO access signal — not "never accessed"
                -1);
    }

    private static MemoryRanker.Candidate entry(String id, String title, String text,
                                                 Instant stamp, Double importance, int accessCount) {
        return new MemoryRanker.Candidate(
                MemoryRanker.Kind.ENTRY, id, "project", title, text, stamp, importance, text,
                accessCount);
    }

    @Test
    void equallyScoredMemoriesAreOrderedByTheirNameNotByARandomId() {
        Instant now = Instant.now();
        // ★ THE IDS ARE CHOSEN AGAINST THE OLD RULE ★ the topic file's id
        // sorts AFTER the entry's id, so the old id tie-break would have
        // put the ENTRY first — deterministically, for every random id.
        for (int i = 0; i < 25; i++) {
            var file = file("zzz-file-id", "prefs.md", "the same text", now, null);
            var entry = entry("aaa-" + UUID.randomUUID(), "this project is built with gradle",
                    "the same text", now, null, 0);

            var ranked = MemoryRanker.rank(List.of(file, entry), "same", List.of());

            assertThat(ranked.get(0).factors().total())
                    .as("★ the two must really be tied — otherwise this test proves nothing")
                    .isEqualTo(ranked.get(1).factors().total());
            assertThat(ranked.get(0).candidate().title())
                    .as("★ the order must be the memory's own name, not a random UUID's "
                            + "first character (iteration " + i + ")")
                    .isEqualTo("prefs.md");
        }
    }

    @Test
    void aFileThatCannotBeReadIsRankedAsUnknownNotAsIrrelevant() throws Exception {
        Path dir = Files.createTempDirectory("mranker-r419t");
        // ★ A DIRECTORY THAT LOOKS LIKE A MEMORY FILE ★ reading it fails
        // the same way a locked file does — an IOException, not an empty
        // file.
        Files.createDirectories(dir.resolve("locked.md"));
        Files.writeString(dir.resolve("real.md"), "the user prefers dark mode");

        var pool = MemoryRecall.candidates(dir, "user", List.of());
        assertThat(pool).hasSize(2);

        var locked = pool.stream()
                .filter(c -> c.title().equals("locked.md")).findFirst().orElseThrow();
        assertThat(locked.textKnown())
                .as("★ a file whose text could not be read must SAY so")
                .isFalse();
        assertThat(locked.text())
                .as("★ an unreadable file has no text — not a fabricated one")
                .isEmpty();

        var ranked = MemoryRanker.rank(pool, "dark mode", List.of());
        assertThat(ranked).hasSize(2);
        for (var r : ranked) {
            assertThat(r.factors().total())
                    .as("★ a missing relevance must be imputed, not propagated as NaN")
                    .isFinite();
        }
        var lockedFactors = ranked.stream()
                .filter(r -> r.candidate().title().equals("locked.md"))
                .findFirst().orElseThrow().factors();
        assertThat(lockedFactors.relevance())
                .as("★ an unreadable memory must not be scored as \"irrelevant\" — "
                        + "that is a claim about the memory the engine cannot make")
                .isGreaterThan(0.0);
    }

    @Test
    void anUnreadableFileDoesNotPushTheRestOfThePoolDown() {
        Instant now = Instant.now();
        var readable = file("readable", "prefs.md", "the user prefers dark mode", now, null);
        var unreadable = new MemoryRanker.Candidate(
                MemoryRanker.Kind.FILE, "locked", "user", "locked.md", "", now, null, "", -1,
                false);
        var unrelated = file("unrelated", "build.md", "the build uses gradle", now, null);

        var ranked = MemoryRanker.rank(List.of(unreadable, readable, unrelated),
                "dark mode", List.of());

        var unreadableFactors = ranked.stream()
                .filter(r -> r.candidate().id().equals("locked")).findFirst().orElseThrow().factors();
        var unrelatedFactors = ranked.stream()
                .filter(r -> r.candidate().id().equals("unrelated")).findFirst().orElseThrow().factors();
        assertThat(unreadableFactors.relevance())
                .as("★ an unreadable memory sits in the MIDDLE (the imputed mean), "
                        + "not at the bottom")
                .isGreaterThan(unrelatedFactors.relevance());
        assertThat(unreadableFactors.relevance())
                .isLessThan(readableRelevance(ranked));
    }

    private static double readableRelevance(List<MemoryRanker.Ranked> ranked) {
        return ranked.stream()
                .filter(r -> r.candidate().id().equals("readable")).findFirst().orElseThrow()
                .factors().relevance();
    }
}
