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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.evals.benchmarks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420d: THE GATE'S OWN BEHAVIOUR, PINNED.
 *
 * <p>★ WHY THE BEHAVIOUR IS PINNED HERE ★ the gate is a piece of
 * policy: "run only when it was asked for AND the credential is
 * there". Policy that is only checked by reading the source is
 * policy that can be rewritten by accident — the whole point of
 * moving the decision into a pure function is that it can be pinned
 * <b>in every case</b>, including the ones this machine cannot
 * produce.
 *
 * <p>★ WHY THE NAMES COME FROM THE CONSTANTS ★ the opt-in property
 * and the credential name are each spelled in exactly ONE place in
 * this module (the gate itself) — a rule the repository-level gate
 * {@code RealLlmTestOptInR420dTest} enforces. Spelling them here
 * again would make that gate red for the wrong reason, so this test
 * asks the constants instead.
 */
class RealLlmTestsR420dTest {

    /**
     * ★ THE WHOLE RULE, IN FOUR CASES ★ neither half ⇒ no; the ask
     * alone ⇒ no; the credential alone ⇒ no; both ⇒ yes.
     */
    @Test
    void theDecisionNeedsBothTheAskAndTheCredential() {
        assertFalse(RealLlmTests.optIn(false, false),
                "neither half ⇒ the test must not run");
        assertFalse(RealLlmTests.optIn(true, false),
                "the ask without the credential ⇒ the test must not run "
                        + "(that is the rule that was drifted: the credential alone used to be enough)");
        assertFalse(RealLlmTests.optIn(false, true),
                "the credential without the ask ⇒ the test must not run "
                        + "(a key on the machine is not a request)");
        assertTrue(RealLlmTests.optIn(true, true),
                "both halves ⇒ the test runs");
    }

    /** the no-argument form must be exactly the pure decision over the two real inputs. */
    @Test
    void theNoArgDecisionIsThePureDecisionOverTheTwoRealInputs() {
        assertEquals(RealLlmTests.optIn(RealLlmTests.askedFor(), RealLlmTests.hasKey()),
                RealLlmTests.optIn());
    }

    /** the credential check must agree with the environment it reads. */
    @Test
    void theCredentialCheckAgreesWithTheEnvironmentItReads() {
        String key = System.getenv(RealLlmTests.ENV);
        assertEquals(key != null && !key.isBlank(), RealLlmTests.hasKey());
    }

    /** the ask check must agree with the property it reads. */
    @Test
    void theAskCheckAgreesWithThePropertyItReads() {
        assertEquals(Boolean.parseBoolean(System.getProperty(RealLlmTests.PROPERTY, "false")),
                RealLlmTests.askedFor());
    }

    /**
     * ★ A SKIP MUST SAY HOW TO COLLECT THE SIGNAL ★ a silent skip is
     * indistinguishable from a test that ran and passed.
     */
    @Test
    void theSkipMessageSaysHowToCollectTheSignal() {
        String msg = RealLlmTests.skipMessage("engine e2e");
        assertTrue(msg.contains("engine e2e"),
                "the message must name what was skipped: " + msg);
        assertTrue(msg.contains(RealLlmTests.PROPERTY),
                "the message must name the opt-in property: " + msg);
        assertTrue(msg.contains(RealLlmTests.ENV),
                "the message must name the credential: " + msg);
    }

    /**
     * ★ THE DOOR MATCHES THE GATE ★ the provider is reachable exactly
     * when the gate says yes — no more (a test that skipped must not
     * be able to reach the provider anyway) and no less (an opted-in
     * run must not be blocked).
     *
     * <p>★ WHY THIS TEST IS NOT VACUOUS ★ it asserts one of two
     * branches, and the branch it takes depends on the machine — but
     * both branches assert something, so there is no run in which the
     * test says nothing.
     */
    @Test
    void theDoorOpensExactlyWhenTheGateSaysYes() {
        if (RealLlmTests.optIn()) {
            assertNotNull(RealLlmTests.client(),
                    "an opted-in run must be able to build a provider client");
            assertNotNull(RealLlmTests.options(),
                    "an opted-in run must be able to build the provider options");
            return;
        }
        IllegalStateException e = assertThrows(IllegalStateException.class, RealLlmTests::client,
                "a test that skipped must not be able to reach the provider anyway");
        assertTrue(e.getMessage().contains(RealLlmTests.PROPERTY),
                "the refusal must say how to open the door: " + e.getMessage());
        assertThrows(IllegalStateException.class, RealLlmTests::options,
                "the options door must be shut in the same way as the client door");
    }
}
