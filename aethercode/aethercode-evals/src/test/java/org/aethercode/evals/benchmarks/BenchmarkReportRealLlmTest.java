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
 * Real-LLM end-to-end benchmark report. Same shape as
 * {@link BenchmarkReportTest} but swaps the {@link MockChatClient} for
 * {@link SpringAiChatClient} targeting MiniMax-M3 (the AetherCode default
 * provider via {@code MINIMAX_API_KEY}).
 *
 * <h2>Why this test exists</h2>
 * {@link MockChatClient} gives a 3.0% baseline (MMLU ~25%, everything else
 * 0% due to format mismatch). Real LLM should beat that on most tasks.
 * It runs only when the run was asked for — see the R420d paragraph
 * below; the old "skip when the credential is unset" rule was not
 * enough, because the machines that HAVE the credential are exactly
 * the ones that would pay for it.
 *
 * <h2>Cost</h2>
 * ~270 tasks × ~1k tokens each ≈ 270k input tokens + ~50k output tokens.
 * Run on demand, not on every CI.
 *
 * <p><b>R382: opt-in via {@code -Daethercode.evals.realLlm=true}.</b>
 * The default build must not silently spend money or 20 minutes, so this
 * report only runs when the flag is set (and {@code MINIMAX_API_KEY} is
 * present). <b>R420d:</b> the two single-call smoke tests next to it
 * ({@link MinimaxM3SmokeTest}, {@link EngineQueryRealLlmTest}) used to
 * stay on the env-var gate alone — "one call each is cheap and worth the
 * signal". That was the wrong trade: cheap is not the problem, the
 * provider's rate limit is, and the 429 on 2026-12-06 turned the whole
 * reactor red for a reason that had nothing to do with the code. All
 * three now ask the same gate, and the gate wants <b>both</b> the flag
 * and the credential.
 */
class BenchmarkReportRealLlmTest {

    @Test
    void runRealLlmBenchmarkReport() {
        // R382: this benchmark is OPT-IN.
        //
        // It issues ~45 real LLM calls (~270k input tokens) across 9
        // benchmarks, so it needs network access, a paid key, and ~20
        // minutes. Leaving it in the default `mvn install` made every
        // build slow, non-hermetic and quietly expensive — and it stalled
        // the 0.2.72 packaging build for 20 minutes straight.
        //
        // The class javadoc already said "Run on demand, not on every CI";
        // this makes the code match that intent. Opt in with:
        //
        //   mvn -pl aethercode-evals test -Daethercode.evals.realLlm=true
        //
        // ★ R420d: THE GATE IS NOW ONE CLASS ★ it used to be spelled
        // out here, while the two single-call smoke tests next to it
        // still ran on the env-var alone — three copies of a rule, one
        // of which had already drifted. `RealLlmTests` is the single
        // spelling now.
        if (!RealLlmTests.optIn()) {
            System.out.println(RealLlmTests.skipMessage("real-LLM report"));
            return;
        }

        // ★ R420d: THE CLIENT COMES FROM THE ONE DOOR ★ the two
        // single-call smoke tests used to build their own clients too,
        // which is why this module had three ways to reach the
        // provider and only one gate.
        SpringAiChatClient client = RealLlmTests.client();
        int sampleSize = 5;
        record BenchDef(String name, String dir,
                        java.util.function.Function<java.nio.file.Path, BenchmarkAdapter> factory) {}
        List<BenchDef> defs = List.of(
            new BenchDef("HumanEval",        "openai_openai_humaneval", HumanEvalAdapter::new),
            new BenchDef("MMLU-philosophy", "mmlu-philosophy",         p -> new MMLUAdapter(p, "philosophy")),
            new BenchDef("SWE-bench",        "swe-bench-verified",      SweBenchAdapter::new),
            new BenchDef("AgentInstruct-os",        "agentinstruct-os",        p -> new AgentInstructAdapter(p, "os")),
            new BenchDef("AgentInstruct-db",        "agentinstruct-db",        p -> new AgentInstructAdapter(p, "db")),
            new BenchDef("AgentInstruct-alfworld",  "agentinstruct-alfworld",  p -> new AgentInstructAdapter(p, "alfworld")),
            new BenchDef("AgentInstruct-webshop",  "agentinstruct-webshop",  p -> new AgentInstructAdapter(p, "webshop")),
            new BenchDef("AgentInstruct-kg",        "agentinstruct-kg",        p -> new AgentInstructAdapter(p, "kg")),
            new BenchDef("AgentInstruct-mind2web",  "agentinstruct-mind2web",  p -> new AgentInstructAdapter(p, "mind2web"))
        );
        // R-paper-batch7-grading: use benchmark-specific system prompts
        // so the LLM replies in the format each grader expects.
        // The default BenchmarkLlmAgent uses a generic prompt that
        // hurts pass@1 on MMLU (need just-letter) and HumanEval
        // (need a python block). We override per-benchmark below.
        java.util.Map<String, BenchmarkLlmAgent> agentByBenchmark = new java.util.HashMap<>();
        for (BenchDef d : defs) {
            agentByBenchmark.put(d.name,
                new BenchmarkLlmAgent(client, BenchmarkSystemPrompt.forBenchmark(d.name)));
        }

        int totalPass = 0, totalAttempt = 0;
        System.out.println();
        System.out.println("=".repeat(78));
        System.out.println("AetherCode Real-LLM (MiniMax-M3) Benchmark Report");
        System.out.println("Sample: first " + sampleSize + " tasks per benchmark");
        System.out.println("=".repeat(78));
        System.out.printf(Locale.ROOT, "%-28s %8s %10s%n", "Benchmark", "Attempt", "Pass@1");
        System.out.println("-".repeat(78));

        for (BenchDef d : defs) {
            java.nio.file.Path dir = BenchmarkReportTest.resolveBenchmarkDir(d.dir);
            if (!java.nio.file.Files.isDirectory(dir)) continue;
            BenchmarkAdapter adapter = d.factory.apply(dir);
            if (adapter.size() == 0) continue;
            BenchmarkLlmAgent agent = agentByBenchmark.get(d.name);
            int n = Math.min(sampleSize, adapter.size());
            int passed = 0;
            for (int i = 0; i < n; i++) {
                BenchmarkTask task = adapter.loadAll().get(i);
                String out = agent.run(task);
                boolean ok = adapter.grade(task, out);
                if (ok) passed++;
                String shortOut = out.length() > 60 ? out.substring(0, 60) + "..." : out;
                shortOut = shortOut.replace("\n", "\\n");
                System.out.printf(Locale.ROOT, "    [%s] task %d: expected=%s, got='%s' -> %s%n",
                    d.name, i, task.expectedOutput(), shortOut, ok ? "PASS" : "FAIL");
            }
            double rate = n == 0 ? 0.0 : (double) passed / n;
            System.out.printf(Locale.ROOT, "%-28s %8d %9.1f%%%n",
                d.name, n, rate * 100);
            totalAttempt += n;
            totalPass += passed;
        }
        System.out.println("-".repeat(78));
        double overall = totalAttempt == 0 ? 0.0 : (double) totalPass / totalAttempt;
        System.out.printf(Locale.ROOT, "%-28s %8d %9.1f%%%n",
            "TOTAL", totalAttempt, overall * 100);
        System.out.println("=".repeat(78));
        System.out.println();

        assertTrue(totalAttempt >= 5, "expected at least 5 task attempts; got " + totalAttempt);
    }
}
