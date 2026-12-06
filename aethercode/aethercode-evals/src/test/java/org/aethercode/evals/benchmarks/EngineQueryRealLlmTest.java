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

import org.aethercode.core.stream.StreamEvent;
import org.aethercode.orchestration.papercompat.PaperCompatTools;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end test of {@link AetherCodeEngine#query(String)} backed by
 * the real MiniMax-M3 ChatClient (via {@code MINIMAX_API_KEY}). The
 * engine is built the same way the daemon's {@code buildEngineForSession}
 * does, then we issue one query and verify the streamed events show
 * the LLM doing real work.
 *
 * <h2>What this proves</h2>
 * The unit tests for {@code PaperCompatTools} / {@code BenchmarkLlmAgent}
 * only exercise the wrappers. This test runs the full
 * {@code AetherCodeEngine} → {@code QueryEngine} → {@code ChatClient}
 * pipeline, including tool dispatch, transcript append, and the
 * paper-compat tool pool. If anything in the chain is broken (env
 * config, dep wiring, query entry point) this test fails.
 *
 * <p><b>R420d:</b> this test used to run whenever
 * {@code MINIMAX_API_KEY} was set — so on the machines that DO have
 * the credential (the ones that would pay for it) it ran inside the
 * default build, and a provider rate limit could turn the whole
 * reactor red for a reason that had nothing to do with the code. It
 * now needs <b>both</b> the opt-in property and the credential, and
 * the provider options come from the one gate ({@link RealLlmTests}).
 */
class EngineQueryRealLlmTest {

    /**
     * ★ R420d: OPTIONS THAT NAME NO PROVIDER ★ a placeholder
     * credential and an unroutable address. The test that uses them
     * only asserts which tools the pool holds — nothing here connects
     * to anything.
     *
     * <p>★ WHY IT MATTERS ★ the engine builds its own client, and
     * the default options read the credential from the environment:
     * building an engine without saying what it wants used to
     * <b>throw</b> when {@code MINIMAX_API_KEY} was unset — so a CI
     * without secrets failed on a test that never talks to a model.
     */
    private static final org.aethercode.core.llm.ChatClient.Options NO_PROVIDER =
        new org.aethercode.core.llm.ChatClient.Options(
            "no-credential-needed", "https://127.0.0.1:1/v1", 1024, 8192, 1.0);

    @Test
    void engineAnswersSimpleQuestionViaRealLlm() {
        // ★ R420d: THE DEFAULT BUILD MUST NOT REACH THE NETWORK ★ this
        // test used to run whenever MINIMAX_API_KEY was set, which made
        // the whole reactor's green/red depend on the provider's rate
        // limit (429 on 2026-12-06 — two failures that had nothing to
        // do with the code). Now it runs only when it is asked for.
        if (!RealLlmTests.optIn()) {
            System.out.println(RealLlmTests.skipMessage("engine e2e"));
            return;
        }

        // Build the engine the same way the daemon does: standard 18 tools
        // + 8 paper-compat tools. We use a tmp cwd so FileWriteTool's
        // sandbox accepts the test path.
        List<org.aethercode.core.tool.Tool> pool = new ArrayList<>(
            org.aethercode.tools.StandardTools.all());
        pool.addAll(new PaperCompatTools().buildAll());

        // ★ R420d: THE ENGINE SAYS WHICH PROVIDER IT USES ★ the
        // default options read the credential out of the environment,
        // so an engine that does not declare them inherits "whatever
        // this machine happens to have" — a second door to the
        // provider, and the one the gate cannot see.
        AetherCodeEngine engine = AetherCodeEngine.builder()
            .cwd(Path.of(System.getProperty("java.io.tmpdir")))
            .tools(pool)
            .options(RealLlmTests.options())
            .build();

        // Run a trivial query. Should produce TextDelta events with the
        // LLM's answer, ending in a RunEnd with stopReason=end_turn.
        long s = System.currentTimeMillis();
        List<StreamEvent> events = new ArrayList<>();
        AtomicInteger textChars = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> stopReasonRef =
            new java.util.concurrent.atomic.AtomicReference<>();
        StringBuilder assembled = new StringBuilder();
        engine.query("Reply with the single letter B and nothing else.").forEach(ev -> {
            events.add(ev);
            if (ev instanceof StreamEvent.TextDelta t) {
                textChars.addAndGet(t.text().length());
                assembled.append(t.text());
            } else if (ev instanceof StreamEvent.RunEnd end) {
                stopReasonRef.set(end.stopReason());
                if (end.finalBlocks() != null) {
                    for (var b : end.finalBlocks()) {
                        if (b instanceof org.aethercode.core.message.ContentBlock.TextBlock tb) {
                            assembled.append(tb.text());
                        }
                    }
                }
            }
        });
        long ms = System.currentTimeMillis() - s;
        String stopReason = stopReasonRef.get();
        String answer = stripThink(assembled.toString()).trim();
        System.out.printf(Locale.ROOT,
            "[engine e2e] elapsed=%dms events=%d textChars=%d stopReason=%s answer='%s'%n",
            ms, events.size(), textChars.get(), stopReason, answer);

        assertNotNull(stopReason, "RunEnd must fire");
        assertFalse(answer.isBlank(), "LLM response must not be blank");
        // the prompt explicitly asks for the single letter B; accept any
        // response that contains B as a recognisable token, OR
        // the full string is exactly B.
        String upper = answer.toUpperCase();
        assertTrue(upper.equals("B") || upper.startsWith("B")
                || upper.contains(" B ") || upper.endsWith("B")
                || upper.contains("B.") || upper.contains("B)"),
            "expected B in response; got: " + answer);
    }

    @Test
    void engineIncludesPaperCompatToolNamesInToolPool() {
        // This test does not need an API key — it just verifies that
        // the engine accepts the paper-compat tools via the standard
        // build path.
        List<org.aethercode.core.tool.Tool> pool = new ArrayList<>(
            org.aethercode.tools.StandardTools.all());
        pool.addAll(new PaperCompatTools().buildAll());

        // ★ R420d: AND IT DOES NOT NEED ONE EITHER ★ this is the
        // method that used to fail on a CI without secrets: building
        // an engine with the default options threw when the
        // credential was missing, even though nothing here reaches a
        // model. Declaring the options makes the test independent of
        // the machine it runs on.
        AetherCodeEngine engine = AetherCodeEngine.builder()
            .cwd(Path.of(System.getProperty("java.io.tmpdir")))
            .tools(pool)
            .options(NO_PROVIDER)
            .build();

        List<String> toolNames = engine.tools().stream().map(org.aethercode.core.tool.Tool::name).toList();
        // 8 paper-compat tools must be present
        long paperCompat = toolNames.stream().filter(n -> n.startsWith("paper_compat_")).count();
        assertEquals(8, paperCompat, "expected 8 paper-compat tools; got: " + paperCompat);
    }

    private static String stripThink(String s) {
        if (s == null) return "";
        return s.replaceAll("(?is)<think>.*?</think>", "").trim();
    }
}
