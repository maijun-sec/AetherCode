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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419p: a RATIO-NORMALISED component that is FLAT across the judged
 * set must not read as "maximum signal" — and must not be zeroed
 * either.
 *
 * <p>★ THE DEFECT ★ the frequency term is
 * {@code log(1+c) / log(1+maxAccessCount)}. When every item in a set
 * has the SAME access count the ratio is 1.0 for every one of them ⇒
 * each item gets the same {@code 0.3 × 1.0 = 0.3} floor ⇒ the
 * composite score can never fall below 0.3 ⇒ <b>the soft-delete
 * threshold (0.05) is unreachable for that whole set</b>. A store
 * whose entries have all been touched once — the common shape, since
 * injection touches every entry it shows — could never forget
 * anything.
 *
 * <p>★ THE FIX ★ a flat frequency falls back to the ABSOLUTE amount
 * of use ({@code c / (c + 10)}): an item really used a lot keeps its
 * protection, an item merely touched once gets no floor it never
 * earned.
 *
 * <p>★ WHY NOT ZERO ★ zeroing it breaks a real contract along the
 * way — R419 pins that "an item that is used a lot must not be
 * forgotten", and a single heavily used item is a set of ONE, hence
 * flat, hence would lose exactly the protection that contract asks
 * for. The defect is that the ratio MANUFACTURES a signal; it is not
 * that an un-discriminating set deserves no protection at all.
 *
 * <p>★ AND WHY ONLY FREQUENCY ★ recency ({@code exp(-Δ/τ)}) and
 * utility (the number in the tag) are ABSOLUTE, not ratios. If every
 * item is ten days old, "0.72 for everyone" is a true statement about
 * that set, and zeroing it would throw the age information away; if
 * every item was explicitly marked {@code utility=0.9}, that is a
 * true statement too. Only the ratio-normalised frequency can turn
 * "no signal" into "full signal", so only it is guarded.
 */
class ForgettingPolicyFlatSignalR419pTest {

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    private static FileBackedMemory.MemoryItem item(String id, List<String> tags,
                                                     Instant updatedAt, long accessCount) {
        return new FileBackedMemory.MemoryItem(
                id, "content-" + id, "user", tags,
                updatedAt, updatedAt,
                Sensitivity.PUBLIC, accessCount, updatedAt);
    }

    /** a store file with the given access counts, written directly so
     *  the timestamps and the counts are exactly what the test says
     *  (add() + touch() would stamp "now"). */
    private static FileBackedMemory storeWith(Path dir, int... accessCounts) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < accessCounts.length; i++) {
            if (i > 0) json.append(',');
            Instant old = NOW.minus(400, ChronoUnit.DAYS);
            json.append("{\"id\":\"item-").append(i).append("\",\"content\":\"c-")
               .append(i).append("\",\"scope\":\"user\",\"tags\":[],")
               .append("\"createdAt\":\"").append(old).append("\",\"updatedAt\":\"").append(old).append("\",")
               .append("\"sensitivity\":\"INTERNAL\",\"accessCount\":").append(accessCounts[i]).append(",")
               .append("\"lastAccessedAt\":\"").append(old).append("\"}");
        }
        json.append(']');
        Path file = dir.resolve("ENTRIES.json");
        Files.writeString(file, json.toString());
        return new FileBackedMemory(file);
    }

    @Test
    void aFlatAccessCountFallsBackToTheAbsoluteCount() {
        Instant t0 = Instant.now();
        var a = item("a", List.of(), t0, 1);
        var b = item("b", List.of(), t0, 1);
        var basis = ForgettingPolicy.basisFor(List.of(a, b));
        assertTrue(basis.frequencyFlat(), "two items with the same count ⇒ flat");

        ForgettingPolicy p = ForgettingPolicy.defaults();
        double f = p.components(a, basis, t0).frequency();
        assertEquals(1.0 / 11.0, f, 1e-9,
                "★ a flat frequency must NOT read as the normalised maximum");
        assertTrue(f < 0.2,
                "an item that was merely touched once must not get a floor, got " + f);
    }

    @Test
    void aFlatSetOfHeavilyUsedItemsKeepsItsProtection() {
        // the R419 contract: "an item that is used a lot must not be
        // forgotten". A single heavily used item is a set of ONE —
        // hence flat — so a flat-set rule that zeroed the component
        // would take away exactly this protection.
        Instant t0 = Instant.now();
        var a = item("a", List.of(), t0, 20);
        var b = item("b", List.of(), t0, 20);
        var basis = ForgettingPolicy.basisFor(List.of(a, b));
        assertTrue(basis.frequencyFlat());

        ForgettingPolicy p = ForgettingPolicy.defaults();
        double f = p.components(a, basis, t0).frequency();
        assertEquals(20.0 / 30.0, f, 1e-9,
                "a heavily used item keeps its protection even in a flat set");
        double s = p.score(a, basis, t0);
        assertTrue(s > ForgettingPolicy.defaults().tombstoneThreshold(),
                "the composite score must stay above the soft-delete threshold, got " + s);
    }

    @Test
    void aFlatFrequencyIsMonotoneInTheAbsoluteCount() {
        Instant t0 = Instant.now();
        ForgettingPolicy p = ForgettingPolicy.defaults();
        double f1 = p.components(item("a", List.of(), t0, 1),
                ForgettingPolicy.basisFor(List.of(item("b", List.of(), t0, 1))), t0).frequency();
        double f5 = p.components(item("a", List.of(), t0, 5),
                ForgettingPolicy.basisFor(List.of(item("b", List.of(), t0, 5))), t0).frequency();
        double f20 = p.components(item("a", List.of(), t0, 20),
                ForgettingPolicy.basisFor(List.of(item("b", List.of(), t0, 20))), t0).frequency();
        assertTrue(f1 < f5 && f5 < f20,
                "more absolute use ⇒ more protection (" + f1 + ", " + f5 + ", " + f20 + ")");
        assertTrue(f20 < 1.0, "no access count may read as the maximum signal");
    }

    @Test
    void aDiscriminatingAccessCountStillCounts() {
        Instant t0 = Instant.now();
        var used = item("a", List.of(), t0, 3);
        var unused = item("b", List.of(), t0, 0);
        var basis = ForgettingPolicy.basisFor(List.of(used, unused));
        assertFalse(basis.frequencyFlat(), "different counts ⇒ the signal discriminates");

        ForgettingPolicy p = ForgettingPolicy.defaults();
        double sUsed = p.score(used, basis, t0);
        double sUnused = p.score(unused, basis, t0);
        assertTrue(sUsed > sUnused,
                "the used item must out-score the unused one (" + sUsed + " vs " + sUnused + ")");
    }

    @Test
    void aFlatRecencyStillCounts() {
        // the refinement: recency is ABSOLUTE, so "everyone is equally
        // old" is real information and must not be zeroed.
        Instant t0 = Instant.now();
        Instant old = t0.minusMillis(10L * 24 * 3600 * 1000);
        var a = item("a", List.of(), old, 0);
        var b = item("b", List.of(), old, 0);
        var basis = ForgettingPolicy.basisFor(List.of(a, b));
        assertTrue(basis.frequencyFlat());

        ForgettingPolicy p = ForgettingPolicy.defaults();
        double s = p.score(a, basis, t0);
        double expected = 0.5 * Math.exp(-10.0 / 30.0);
        assertEquals(expected, s, 1e-6,
                "a flat recency is a true statement about the set, not a missing signal");
    }

    @Test
    void aFlatUtilityStillCounts() {
        Instant t0 = Instant.now();
        var a = item("a", List.of("utility=0.9"), t0, 0);
        var b = item("b", List.of("utility=0.9"), t0, 0);
        var basis = ForgettingPolicy.basisFor(List.of(a, b));
        ForgettingPolicy p = ForgettingPolicy.defaults();
        double s = p.score(a, basis, t0);
        assertEquals(0.5 * 1.0 + 0.2 * 0.9, s, 1e-9,
                "an explicitly important item must keep its utility weight");
    }

    @Test
    void theOldSignatureKeepsItsContract() {
        // callers that pass only a divisor (no basis) must keep the
        // pre-R419p numbers — the old signature is untouched.
        Instant t0 = Instant.now();
        var a = item("a", List.of(), t0, 1);
        ForgettingPolicy p = ForgettingPolicy.defaults();
        assertEquals(1.0, p.components(a, 1, t0).frequency(), 1e-9,
                "the old divisor-only signature must not change behaviour");
    }

    @Test
    void theDecayPassCanNowForgetAUniformlyAccessedSet(@TempDir Path dir) throws Exception {
        // ★ THE PRODUCTION SHAPE ★ every entry was touched exactly
        // once (injection touches what it shows) and then nothing
        // happened for 400 days. Under the old ratio each of them
        // scored 0.3 on frequency alone ⇒ the composite could not fall
        // below 0.3 ⇒ the soft-delete could not fire for this store,
        // ever.
        FileBackedMemory store = storeWith(dir, 1, 1);
        ForgettingPolicy p = ForgettingPolicy.defaults();

        var report = p.runDecayPass(store, false, NOW);
        assertEquals(2, report.tombstoned(),
                "★ a set whose items all have the same access count must still be forgettable");
        assertEquals(0, store.size());
    }

    @Test
    void aUniformlyAccessedSetStillKeepsItsHeavyUsers(@TempDir Path dir) throws Exception {
        // the other half of the same contract: a flat set is not a
        // licence to forget everything.
        FileBackedMemory heavy = storeWith(dir, 20, 20);
        assertTrue(ForgettingPolicy.basisFor(heavy.all()).frequencyFlat(),
                "two items with twenty accesses each are still a flat set");

        ForgettingPolicy p = ForgettingPolicy.defaults();
        var report = p.runDecayPass(heavy, false, NOW);
        assertEquals(0, report.tombstoned(),
                "★ an item that was used a lot must not be forgotten");
        assertEquals(2, heavy.size());
    }

    @Test
    void aDiscriminatingSetStillProtectsTheUsedItem(@TempDir Path dir) throws Exception {
        FileBackedMemory store = new FileBackedMemory(dir.resolve("ENTRIES.json"));
        var used = store.add("used", "user", List.of());
        store.touch(used.id());
        store.add("unused", "user", List.of());

        ForgettingPolicy p = new ForgettingPolicy(0.5, 0.3, 0.2,
                ForgettingPolicy.DEFAULT_TAU_MS, 0.7, 0.6, 0);
        var report = p.runDecayPass(store, false, Instant.now());
        assertEquals(1, report.tombstoned(),
                "only the item with no access signal may be forgotten");
        assertTrue(store.all().stream().anyMatch(it -> it.id().equals(used.id())),
                "the used item must survive");
    }
}
