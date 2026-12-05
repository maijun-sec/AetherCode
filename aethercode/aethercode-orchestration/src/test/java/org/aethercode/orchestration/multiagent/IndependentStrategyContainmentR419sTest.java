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

package org.aethercode.orchestration.multiagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * R419s (B9): the four strategies must agree on what a failed member
 * means.
 *
 * <p>★ THE GAP ★ {@code VoteStrategy} / {@code DebateStrategy} /
 * {@code CritiqueStrategy} all contained a member's crash — they
 * substituted a sentinel and carried on. {@code IndependentStrategy}
 * did not: one member's failure killed the whole ensemble. Same intent,
 * four spellings, and the odd one out was the strategy the ensemble
 * RPC leans on for the simplest case.
 */
class IndependentStrategyContainmentR419sTest {

    /** a member that always throws */
    private static final AgentFn<String> broken = new AgentFn<>() {
        @Override
        public String respond(String prompt, List<String> peers) {
            throw new IllegalStateException("the provider is down");
        }
        @Override
        public String name() { return "broken"; }
    };

    /** a member that answers */
    private static final AgentFn<String> fine = new AgentFn<>() {
        @Override
        public String respond(String prompt, List<String> peers) { return "ANSWER"; }
        @Override
        public String name() { return "fine"; }
    };

    @Test
    void oneBrokenMemberDoesNotSinkTheEnsemble() {
        var result = new IndependentStrategy<String>().run("p", List.of(fine, broken));

        assertEquals(2, result.perAgent().size(),
                "both members must be in the report");
        assertEquals("ANSWER", result.winner(),
                "the working member must still be able to win");
    }

    @Test
    void theSentinelIsTheOtherStrategiesSentinel() {
        var result = new IndependentStrategy<String>().run("p", List.of(broken));

        assertEquals(1, result.perAgent().size());
        String out = result.perAgent().get(0).output();
        assertTrue(out.startsWith("<<agent-failed:broken:"),
                "the sentinel must be the shape the other three strategies use: " + out);
    }

    @Test
    void aNullAnswerIsAlsoContained() {
        AgentFn<String> nullish = new AgentFn<>() {
            @Override
            public String respond(String prompt, List<String> peers) { return null; }
            @Override
            public String name() { return "nullish"; }
        };
        var result = new IndependentStrategy<String>().run("p", List.of(nullish));

        assertTrue(result.perAgent().get(0).output().startsWith("<<agent-failed:nullish:"),
                "a null answer is a failure, not an answer: " + result);
    }
}
