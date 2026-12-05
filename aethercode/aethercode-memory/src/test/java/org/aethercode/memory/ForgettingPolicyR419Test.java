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
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — the forgetting policy must actually forget, and what it
 * forgets must be RECOVERABLE.
 *
 * <p>Before this round the soft-delete was dead code twice over:
 *
 * <ul>
 *   <li>it could never FIRE — the composite score had a floor of 0.1
 *       (the "utility" term defaulted to 0.5 and carries a 0.2
 *       weight), and both thresholds (tombstone 0.05, prune 0.01)
 *       sat below that floor;</li>
 *   <li>it was not soft — the pass called {@code remove()}, a HARD
 *       delete, while the class javadoc promised the item is moved to
 *       {@code .trash/} and stays recoverable.</li>
 * </ul>
 *
 * <p>It also had a THIRD defect: the "frequency" signal was derived
 * from the item's AGE, so the oldest never-touched item looked like
 * the most-used one — the signal pointed the wrong way.
 */
class ForgettingPolicyR419Test {

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    /**
     * write a store file with ONE item whose timestamps are given.
     * Writing the file directly (rather than adding and rewriting
     * timestamps) keeps the fixture deterministic — {@code add()}
     * stamps three separate {@code Instant.now()} values, so a
     * string replace would only ever catch one of them.
     */
    private static FileBackedMemory storeWith(Path dir, Instant when, long accessCount) throws Exception {
        Path file = dir.resolve("memory.json");
        String json = "[{\"id\":\"m1\",\"content\":\"a fact\",\"scope\":\"user\",\"tags\":[],"
                + "\"createdAt\":\"" + when + "\",\"updatedAt\":\"" + when + "\","
                + "\"sensitivity\":\"INTERNAL\",\"accessCount\":" + accessCount + ","
                + "\"lastAccessedAt\":\"" + when + "\"}]";
        Files.writeString(file, json);
        return new FileBackedMemory(file);
    }

    @Test
    void aStaleItemIsTombstonedNotDeleted(@TempDir Path dir) throws Exception {
        FileBackedMemory store = storeWith(dir, NOW.minus(400, ChronoUnit.DAYS), 0);

        ForgettingPolicy.Report report = ForgettingPolicy.defaults().runDecayPass(store, false, NOW);

        assertThat(report.tombstoned())
                .as("a 400-day-old, never-accessed item must be tombstoned")
                .isEqualTo(1);
        assertThat(store.size())
                .as("a tombstoned item leaves the live list")
                .isZero();
    }

    @Test
    void aTombstonedItemIsRecoverable(@TempDir Path dir) throws Exception {
        FileBackedMemory store = storeWith(dir, NOW.minus(400, ChronoUnit.DAYS), 0);
        String id = store.all().get(0).id();

        ForgettingPolicy.defaults().runDecayPass(store, false, NOW);

        // the item must be in the trash, not gone.
        assertThat(store.trashed()).hasSize(1);
        assertThat(store.trashed().get(0).id()).isEqualTo(id);
        // the trash lives under `.trash/` next to the store's file.
        assertThat(dir.resolve(".trash")).exists();

        // and it can be put back.
        assertThat(store.restore(id)).isTrue();
        assertThat(store.size()).isEqualTo(1);
        assertThat(store.all().get(0).content()).contains("a fact");
        assertThat(store.trashed()).isEmpty();
    }

    @Test
    void aFreshItemSurvives(@TempDir Path dir) throws Exception {
        FileBackedMemory store = storeWith(dir, NOW.minus(5, ChronoUnit.MINUTES), 0);

        ForgettingPolicy.Report report = ForgettingPolicy.defaults().runDecayPass(store, false, NOW);

        assertThat(report.tombstoned()).isZero();
        assertThat(store.size()).isEqualTo(1);
    }

    @Test
    void anItemInsideTheGraceWindowSurvives(@TempDir Path dir) throws Exception {
        // 3 days old — below the 7-day tombstone window, so it is
        // stale enough to score low but not old enough to be dropped.
        FileBackedMemory store = storeWith(dir, NOW.minus(3, ChronoUnit.DAYS), 0);

        ForgettingPolicy.Report report = ForgettingPolicy.defaults().runDecayPass(store, false, NOW);

        assertThat(report.tombstoned()).isZero();
        assertThat(store.size()).isEqualTo(1);
    }

    @Test
    void aFrequentlyUsedItemSurvives(@TempDir Path dir) throws Exception {
        // 400 days old — the recency signal is dead — but used 20
        // times. The FREQUENCY signal must read the real access
        // counter; before R419 it read the item's AGE, so this item
        // looked maximally used and the opposite case (never used)
        // looked unused.
        FileBackedMemory store = storeWith(dir, NOW.minus(400, ChronoUnit.DAYS), 20);

        ForgettingPolicy.Report report = ForgettingPolicy.defaults().runDecayPass(store, false, NOW);

        assertThat(report.tombstoned())
                .as("an item that is used a lot must not be forgotten")
                .isZero();
        assertThat(store.size()).isEqualTo(1);
    }

    @Test
    void pruneStillHardDeletes(@TempDir Path dir) throws Exception {
        // the hard-delete path is a different operation and must stay
        // a hard delete: the tombstone is the RECOVERABLE one.
        FileBackedMemory store = storeWith(dir, NOW.minus(2000, ChronoUnit.DAYS), 0);

        ForgettingPolicy.Report report = ForgettingPolicy.defaults().prune(store, NOW);

        assertThat(report.pruned()).isEqualTo(1);
        assertThat(store.size()).isZero();
        assertThat(store.trashed())
                .as("a hard prune does not go through the trash")
                .isEmpty();
    }
}
