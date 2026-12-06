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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.engine.springai.SpringAiChatClient;

/**
 * R420d: ONE GATE FOR EVERY TEST THAT TALKS TO A REAL PROVIDER.
 *
 * <p>★ THE PROBLEM ★ three test classes in this module call a real
 * MiniMax endpoint. One of them ({@code BenchmarkReportRealLlmTest})
 * was made opt-in in R382 — it issues ~45 calls and ~270k input
 * tokens, so leaving it in the default build was slow, non-hermetic
 * and quietly expensive. The other two make exactly <b>one</b> call
 * each, and R382 kept them on the env-var gate: "cheap and worth the
 * signal".
 *
 * <p>★ WHY THAT WAS THE WRONG TRADE ★ cheap is not the problem;
 * <b>the provider's mood</b> is. On 2026-12-06 the provider answered
 * {@code 429 Too Many Requests} and the whole reactor went red in
 * {@code aethercode-evals} — <b>two failures that had nothing to do
 * with the code</b>:
 *
 * <pre>
 * [engine e2e] elapsed=8504ms events=3 textChars=0
 *   stopReason=error: TooManyRequests: 429 Too Many Requests ...
 * </pre>
 *
 * ⇒ The build's green/red ended up depending on a third party's
 * rate limit. That is the same defect as the expensive benchmark,
 * only smaller: <b>a test that needs a secret and the network is a
 * job, not a test</b> (Lesson 1220 — "the key is set" is not "please
 * run").
 *
 * <p>★ THE RULE ★ a test that reaches the network runs only when it
 * is <b>asked for</b>: the opt-in property AND the credential. Both
 * have to be there, because either one alone means "I meant to run
 * it" without the other half.
 *
 * <p>★ WHY IT IS ONE CLASS ★ three copies of a gate is three gates
 * that drift — and one of them already had drifted (the two smoke
 * tests were still on the old env-var-only rule while their
 * neighbour had moved). The gate now has one spelling, and
 * {@code RealLlmTestOptInR420dTest} pins it.
 *
 * <p>★ WHY THE DOOR IS STRUCTURAL ★ a rule that every test has to
 * remember is a rule that some test will forget. So the provider
 * client is not built by the tests any more: <b>this class is the
 * only place in the module that can hand one out</b>
 * ({@link #client()}), and the only other way to reach the model —
 * an engine bound to the default client — is closed by requiring
 * every engine in this module to declare its options explicitly
 * (the default reads the credential from the environment, so an
 * engine that does not say what it wants inherits "whatever this
 * machine happens to have").
 *
 * <p>★ WHAT THIS DOES NOT ANSWER ★ it says nothing about whether a
 * model call is <i>appropriate</i> — only about whether it was
 * asked for. And it cannot see a call that leaves the module by
 * another route (a raw HTTP client, a shell command). The gate
 * covers the paths this module actually has; it is not a sandbox.
 */
final class RealLlmTests {

    /** the opt-in property: {@code -Daethercode.evals.realLlm=true}. */
    static final String PROPERTY = "aethercode.evals.realLlm";

    /** the credential the provider needs. */
    static final String ENV = "MINIMAX_API_KEY";

    private RealLlmTests() {}

    /**
     * ★ THE PURE DECISION ★ the whole rule, with no environment in
     * it, so it can be pinned exhaustively (all four combinations)
     * instead of "the machine we happen to run on".
     *
     * <p>★ WHY IT IS A SEPARATE FUNCTION ★ the impure part is only
     * the two reads (the property, the environment). Once they are
     * read, the decision is arithmetic — and a decision that can be
     * written down can be tested in every case, including the ones
     * this machine cannot produce.
     *
     * @param askedFor           whether the run was asked for
     * @param credentialPresent  whether the credential is there
     * @return true only when BOTH are true
     */
    static boolean optIn(boolean askedFor, boolean credentialPresent) {
        return askedFor && credentialPresent;
    }

    /**
     * Whether the run was asked for.
     *
     * @return true when the opt-in property is set to true
     */
    static boolean askedFor() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY, "false"));
    }

    /**
     * Whether a test that needs a real provider should run.
     *
     * @return true only when the test was <b>asked for</b> (the
     *         property) AND the credential is present
     */
    static boolean optIn() {
        return optIn(askedFor(), hasKey());
    }

    /** whether the credential is present at all. */
    static boolean hasKey() {
        String key = System.getenv(ENV);
        return key != null && !key.isBlank();
    }

    /**
     * ★ THE ONE DOOR TO A PROVIDER CLIENT ★
     *
     * <p>★ WHY A DOOR AND NOT A HELPER ★ the tests used to build
     * their own clients, which meant the gate could only see them if
     * it read every test file. Now the client comes from here, so
     * "does this test reach the provider?" is answered by one place
     * — and the gate's own rule is enforced by construction rather
     * than by everyone remembering to call it.
     *
     * @return a client for the default provider
     * @throws IllegalStateException when the run was not asked for
     */
    static SpringAiChatClient client() {
        if (!optIn()) {
            throw new IllegalStateException("the real provider is available only when -D"
                    + PROPERTY + "=true and " + ENV + " is set");
        }
        return new SpringAiChatClient("MiniMax-M3", SpringAiChatClient.minimaxDefaults());
    }

    /**
     * The options for an engine that really talks to the provider.
     *
     * <p>★ WHY OPTIONS AND NOT A CLIENT ★ an engine builds its own
     * client, so handing it options is how a test says "use the real
     * provider" without building a client itself. The engine path
     * would otherwise be a second door.
     *
     * @return the provider options (which carry the credential)
     */
    static ChatClient.Options options() {
        if (!optIn()) {
            throw new IllegalStateException("the real provider is available only when -D"
                    + PROPERTY + "=true and " + ENV + " is set");
        }
        return SpringAiChatClient.minimaxDefaults();
    }

    /**
     * The line a skipped test prints.
     *
     * <p>★ WHY IT NAMES THE FLAG ★ a silent skip is indistinguishable
     * from a test that ran and passed — and the whole point of the
     * gate is that the default build is green <b>without</b> talking
     * to a provider. A reader who sees the line knows the signal was
     * not collected, and knows how to collect it.
     */
    static String skipMessage(String what) {
        return "[skip] " + what + " skipped: the default build does not talk to a real "
                + "provider. Run it on demand with -D" + PROPERTY + "=true and " + ENV
                + " set.";
    }
}
