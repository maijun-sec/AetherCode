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

package org.aethercode.orchestration.verifier;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419n (B7): the rule set of the red-flag gate.
 *
 * <p>★ WHAT IS PINNED HERE ★ the DEFAULT rule set must reject the
 * unambiguous malformed responses (empty, repeated-character) and must
 * NOT reject the ones that fire on ordinary prose — above all
 * {@code BRACKET_IMBALANCE}, which counts braces over the whole
 * response and therefore trips on "see (below" and on any half-written
 * code snippet. A gate that fires on ordinary answers is worse than no
 * gate: it burns a model call on every turn.
 */
class RedFlagResponseQualityGateR419nTest {

    @Test
    void emptyResponseIsRejected() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        String reason = gate.rejectReason("");
        assertNotNull(reason, "an empty response is malformed by definition");
        assertTrue(reason.startsWith("EMPTY"), "expected the EMPTY rule, got: " + reason);
    }

    @Test
    void nullResponseIsRejected() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        assertNotNull(gate.rejectReason(null), "a null response is malformed by definition");
    }

    @Test
    void degenerateRepeatRunIsRejected() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        String reason = gate.rejectReason("here comes the answer aaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertNotNull(reason, "a stuck decoder must be rejected");
        assertTrue(reason.startsWith("REPEAT_RUN"), "expected the REPEAT_RUN rule, got: " + reason);
    }

    @Test
    void ordinaryProseIsNotRejected() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        assertNull(gate.rejectReason("Sure — here is the answer you asked for."),
                "an ordinary answer must pass the gate");
    }

    @Test
    void bracketImbalanceIsNotInTheDefaultSet() {
        // The false-positive guard: a reply that merely MENTIONS a paren,
        // or quotes a half-written snippet, must not be thrown away.
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        assertNull(gate.rejectReason("see (below for the details"),
                "BRACKET_IMBALANCE must not reject ordinary prose");
        assertNull(gate.rejectReason("here is the snippet:\n```java\nvoid f() {\n```"),
                "BRACKET_IMBALANCE must not reject a half-written snippet");
        assertTrue(!RedFlagResponseQualityGate.DEFAULT_RULES.contains("BRACKET_IMBALANCE"),
                "BRACKET_IMBALANCE must not be a default rule");
    }

    @Test
    void shortAndLongAreNotInTheDefaultSet() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        assertNull(gate.rejectReason("OK"), "a short answer is not a malformed answer");
        StringBuilder big = new StringBuilder();
        // a long answer made of VARIED characters — a run of 60,000
        // identical characters would be a REPEAT_RUN, not a long answer.
        for (int i = 0; i < 6_000; i++) big.append("abcdefghij");
        assertNull(gate.rejectReason(big.toString()),
                "a long answer is not a malformed answer by default");
    }

    @Test
    void anExplicitRuleSetCanAddBracketImbalance() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate(
                new RedFlagDetector(),
                Set.of("EMPTY", "REPEAT_RUN", "BRACKET_IMBALANCE"));
        String reason = gate.rejectReason("see (below for the details");
        assertNotNull(reason, "an explicitly enabled rule must reject");
        assertTrue(reason.startsWith("BRACKET_IMBALANCE"), "got: " + reason);
    }

    @Test
    void nullOrEmptyRuleSetFallsBackToTheDefault() {
        assertEquals(RedFlagResponseQualityGate.DEFAULT_RULES,
                new RedFlagResponseQualityGate(new RedFlagDetector(), null).rules());
        assertEquals(RedFlagResponseQualityGate.DEFAULT_RULES,
                new RedFlagResponseQualityGate(new RedFlagDetector(), Set.of()).rules());
    }

    @Test
    void shouldDiscardAgreesWithRejectReason() {
        RedFlagResponseQualityGate gate = new RedFlagResponseQualityGate();
        assertTrue(gate.shouldDiscard(""), "shouldDiscard must agree with rejectReason");
        assertTrue(!gate.shouldDiscard("a normal answer"),
                "shouldDiscard must agree with rejectReason");
    }
}
