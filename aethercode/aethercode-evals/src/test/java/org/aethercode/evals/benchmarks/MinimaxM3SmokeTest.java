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

package org.aethercode.evals.benchmarks;

import org.aethercode.engine.springai.SpringAiChatClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Smoke test for MiniMax-M3 connectivity. Single task, single call, verify
 * a sensible answer comes back. Run first before the full
 * {@link BenchmarkReportRealLlmTest} so we don't burn 270 calls on a
 * misconfigured provider.
 *
 * <p><b>R420d:</b> it needs the opt-in property AND the credential —
 * one call is cheap, but the provider's rate limit is not something
 * this repository controls. The provider client comes from the one
 * gate, {@link RealLlmTests}.
 */
class MinimaxM3SmokeTest {

    @Test
    void minimaxM3AnswersSimpleMMLU() {
        // ★ R420d: THE DEFAULT BUILD MUST NOT REACH THE NETWORK ★ one
        // call is cheap, but the provider's rate limit is not something
        // this repository controls — the 429 on 2026-12-06 turned the
        // whole reactor red for a reason that had nothing to do with
        // the code. Now it runs only when it is asked for.
        if (!RealLlmTests.optIn()) {
            System.out.println(RealLlmTests.skipMessage("minimax M3 smoke"));
            return;
        }

        // ★ R420d: THE CLIENT COMES FROM THE ONE DOOR ★ building one
        // here would be a second door, and the gate could not see it —
        // a gate that only sees the doors it knows about is not a
        // gate. RealLlmTests.client() refuses to open unless the run
        // was asked for AND the credential is there.
        SpringAiChatClient client = RealLlmTests.client();
        BenchmarkLlmAgent agent = new BenchmarkLlmAgent(client,
            "You are a careful multiple-choice test taker. Reply with exactly one letter A, B, C, or D.");

        // A trivial MMLU-style question with a known answer (B = 4).
        BenchmarkTask task = new BenchmarkTask(
            "smoke-0",
            "Question: What is 2 + 2?\nA. 3\nB. 4\nC. 5\nD. 6\nAnswer:",
            "B",
            List.of("A", "B", "C", "D"),
            java.util.Map.of()
        );

        long s = System.currentTimeMillis();
        String out = agent.run(task);
        long ms = System.currentTimeMillis() - s;

        System.out.printf(Locale.ROOT, "MiniMax-M3 smoke call: %d ms, response='%s'%n", ms, out);
        assertNotNull(out, "response must not be null");
        assertFalse(out.isBlank(), "response must not be blank");

        // accept any of: think block stripped to a single letter, or B mentioned as token.
        // MiniMax-M3 often prepends <think>...</think> blocks; strip them first.
        String stripped = out.replaceAll("(?s)<think>.*?</think>", "").trim();
        char firstUpper = stripped.isEmpty() ? '?' : Character.toUpperCase(stripped.charAt(0));
        boolean pass = "ABCD".indexOf(firstUpper) >= 0
            || out.contains(" B ") || out.endsWith(" B") || out.endsWith("B\n")
            || out.contains("B. ") || out.contains("B)")
            || out.toUpperCase().contains("OPTION B")
            || out.toUpperCase().contains("ANSWER IS B");
        assertTrue(pass,
            "expected response to mention B (4). stripped='" + stripped + "', raw='" + out + "'");
    }
}
