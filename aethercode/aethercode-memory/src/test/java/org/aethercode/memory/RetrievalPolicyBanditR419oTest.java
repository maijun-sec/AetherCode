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

import java.time.Instant;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419o (B5): the retrieval bandit, armed.
 *
 * <p>★ WHAT IS PINNED ★ (a) an episode with a REAL signal updates the
 * posterior; (b) an episode with NO signal (nothing in the pool
 * mentions the query) does not — a constant signal is worse than no
 * signal; (c) the reward is measured on the selection the model
 * actually saw; (d) the incumbent ranking is one of the arms, so the
 * bandit cannot silently drop the recency / frequency / importance
 * factors.
 */
class RetrievalPolicyBanditR419oTest {

    private static MemoryRanker.Candidate cand(String id, String title, String text, Instant stamp) {
        return new MemoryRanker.Candidate(MemoryRanker.Kind.FILE, id, "project", title, text,
                stamp, null, "payload:" + id, -1);
    }

    private static List<MemoryRanker.Candidate> pool() {
        Instant now = Instant.now();
        return List.of(
                cand("a", "dark-mode.md", "the user prefers dark mode in the editor", now),
                cand("b", "build.md", "the build command is mvn -B install", now.minusSeconds(3600)),
                cand("c", "misc.md", "unrelated notes about the weather", now.minusSeconds(7200)));
    }

    @Test
    void anEpisodeWithSignalUpdatesThePosterior() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(7));
        var pool = pool();
        var sel = b.rank(pool, "dark mode", List.of(), null);
        assertTrue(sel.episode(), "the pool mentions the query ⇒ there IS a signal");
        assertNotNull(sel.arm());
        assertEquals(0, b.episodesRecorded(), "nothing is learned before the outcome is observed");
        b.observe(sel, sel.ranked(), "dark mode", List.of());
        assertEquals(1, b.episodesRecorded());
        assertEquals(1, b.armEpisodes(sel.arm()));
    }

    @Test
    void noSignalMeansNoEpisode() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(7));
        var sel = b.rank(pool(), "quantum chromodynamics", List.of(), null);
        assertFalse(sel.episode(), "nothing in the pool mentions the query ⇒ no signal");
        assertNull(sel.arm(), "the bandit must not pick an arm it cannot learn from");
        assertFalse(sel.ranked().isEmpty(), "the incumbent ranking is still returned");
        b.observe(sel, sel.ranked(), "quantum chromodynamics", List.of());
        assertEquals(0, b.episodesRecorded(),
                "a constant zero would teach the bandit that every arm is bad");
    }

    @Test
    void theRewardIsMeasuredOnTheSelectionTheModelSaw() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(11));
        var pool = pool();
        var sel = b.rank(pool, "dark mode", List.of(), null);
        // the model saw a selection that mentions the query ⇒ reward 1
        var hit = sel.ranked().stream()
                .filter(r -> r.candidate().id().equals("a"))
                .toList();
        b.observe(sel, hit, "dark mode", List.of());
        double afterHit = b.posteriorMean(sel.arm());
        assertTrue(afterHit > 0.5, "a selection that mentions the query must score 1");

        // the model saw a selection that does NOT mention it ⇒ reward 0
        var miss = sel.ranked().stream()
                .filter(r -> !r.candidate().id().equals("a"))
                .toList();
        RetrievalPolicyBandit b2 = new RetrievalPolicyBandit(new Random(11));
        var sel2 = b2.rank(pool, "dark mode", List.of(), null);
        b2.observe(sel2, miss, "dark mode", List.of());
        assertTrue(b2.posteriorMean(sel2.arm()) < 0.5,
                "a selection that misses the query must score 0");
    }

    @Test
    void theIncumbentRankingIsOneOfTheArms() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(3));
        var pool = pool();
        var unified = b.rankWithArm(RetrievalPolicyBandit.Arm.UNIFIED, pool, "dark mode", List.of(), null);
        var reference = MemoryRanker.rank(pool, "dark mode", List.of());
        assertEquals(reference.size(), unified.size());
        for (int i = 0; i < reference.size(); i++) {
            assertEquals(reference.get(i).candidate().id(), unified.get(i).candidate().id(),
                    "the UNIFIED arm must BE the incumbent ranking");
        }
        assertEquals(4, RetrievalPolicyBandit.Arm.values().length);
    }

    @Test
    void theLexicalArmRanksByRelevanceAndTheRecencyArmByRecency() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(5));
        var pool = pool();
        var lexical = b.rankWithArm(RetrievalPolicyBandit.Arm.LEXICAL, pool, "dark mode", List.of(), null);
        assertEquals("a", lexical.get(0).candidate().id(),
                "the lexical arm must put the query-relevant memory first");
        var recency = b.rankWithArm(RetrievalPolicyBandit.Arm.RECENCY, pool, "dark mode", List.of(), null);
        assertEquals("a", recency.get(0).candidate().id(),
                "the freshest candidate leads the recency arm here");
    }

    @Test
    void theSideQueryArmPromotesThePicks() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(5));
        var pool = pool();
        var ranked = b.rankWithArm(RetrievalPolicyBandit.Arm.SIDE_QUERY, pool, "dark mode", List.of(),
                (query, r) -> List.of("misc.md"));
        assertEquals("c", ranked.get(0).candidate().id(),
                "the side query's picks must be promoted to the front");
        assertEquals("misc.md", ranked.get(0).candidate().title());
    }

    @Test
    void anEmptyPoolIsNotAnEpisode() {
        RetrievalPolicyBandit b = new RetrievalPolicyBandit(new Random(1));
        var sel = b.rank(List.of(), "dark mode", List.of(), null);
        assertFalse(sel.episode());
        assertTrue(sel.ranked().isEmpty());
        assertEquals(0, b.episodesRecorded());
    }
}
