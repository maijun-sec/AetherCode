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

package org.aethercode.core.intent;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R491: THE VERDICT-LEVEL ANSWER, AND AN ACCESSOR THAT SAYS WHAT IT MEASURES.
 *
 * <h2>★ THE GAP THIS CLASS EXISTS FOR ★</h2>
 *
 * <p>The register's row 147 said {@code Intent.isConfident()} and the
 * published REASON disagreed. The accessor was named "confident" — which
 * reads as "the verdict is confident" — while what it measured was one
 * axis: whether the DOMAIN axis recognised the KIND. And it had no
 * production reader at all, so the name was the only thing a reader had.
 *
 * <p>⇒ Two different shapes of the same defect, and both are closed here:
 *
 * <ol>
 *   <li>★ <b>THE NAME NOW SAYS WHAT IT MEASURES.</b> {@code isConfident()}
 *       became {@link IntentClassifier.Intent#hasDomainSignal()} — it
 *       measures the DOMAIN axis, and now the name says so.</li>
 *   <li>★ <b>THE VERDICT-LEVEL QUESTION HAS ITS OWN ANSWER.</b> "did EITHER
 *       axis recognise something?" is a question the KIND cannot answer:
 *       the label is the DOMAIN axis's, and it says UNCERTAIN while the
 *       CAPABILITY axis matched. That answer is
 *       {@link IntentClassifier.Intent#isRecognized()}, and it is the one
 *       the wire publishes.</li>
 * </ol>
 *
 * <h2>★ WHY THE TWO AXES' ANSWERS CANNOT DISAGREE ★</h2>
 * <p>When the domain axis says UNCERTAIN, a capability grant can only have
 * come from the capability axis' OWN signal: the one rule that grants
 * without a reason of its own fires only for CODE_CHANGE / OPS, and those
 * kinds are never UNCERTAIN. ⇒ ⇒ so "the domain axis recognised it, or the
 * capability axis granted it" IS "one of the two axes recognised something".
 *
 * <p>★ THE SHAPE IS PINNED BY THE GATE ★ {@code
 * scripts/check-verdict-recognized.py} measures the composition itself (one
 * place, one implementation, both carriers publishing the same key) — and
 * the Java module's tests are not in the gate manifest, so an invariant
 * only they know about is an invariant the fast gates cannot see.
 *
 * <h2>★ WHAT THIS CLASS PINS ★</h2>
 *
 * <ul>
 *   <li>the DOMAIN accessor measures the DOMAIN axis and nothing else;</li>
 *   <li>★ <b>the VERDICT accessor answers for a capability-only turn</b> —
 *       the turn whose label says "未识别" while it holds the write
 *       channel;</li>
 *   <li>the two accessors agree with each other on every corpus entry
 *       (one implementation, not two that can drift);</li>
 *   <li>★ <b>the old name is GONE</b> — measured by reflection, because a
 *       rename that leaves the old name behind is two answers to one
 *       question;</li>
 *   <li>★ <b>the verdict did not move</b> — this round renamed an accessor
 *       and added one; it changed no decision.</li>
 * </ul>
 */
class IntentClassifierR491Test {

    private static IntentClassifier.Intent of(String prompt) {
        return IntentClassifier.classify(prompt);
    }

    /**
     * ★ THE CORPUS ★ the prompts and the two axis answers, taken from
     * R487's measured matrix (that round pinned the reason's WORDS; this
     * round changed the accessors' NAMES and added one — so the corpus
     * must not move).
     */
    private static final Map<String, Object[]> CORPUS = corpus();

    private static Map<String, Object[]> corpus() {
        Map<String, Object[]> c = new LinkedHashMap<>();
        c.put("帮我写一份 X 的设计稿",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.TRUE});
        c.put("写一首关于秋天的打油诗，保存到 poem.txt",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.TRUE});
        c.put("写一首关于秋天的打油诗",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        c.put("帮我解释一下设计稿的结构",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        c.put("设计稿应该包含哪些章节？",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        c.put("这个文档是谁写的",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        c.put("这个方案是谁起草的",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        c.put("帮我找一下 Spring Boot 4 的官方文档",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        c.put("解释一下 checkpoint 和 hook 的关系",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        c.put("查一下 Java 21 的虚拟线程",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        c.put("这个不生效，帮我修一下",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.TRUE});
        c.put("订单接口偶发超时，帮我定位一下原因",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.FALSE});
        c.put("帮我复现一下这个偶发超时",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.TRUE});
        c.put("实现一个 LRU 缓存模块",
                new Object[] {IntentClassifier.Kind.CODE_CHANGE, Boolean.TRUE});
        c.put("把 AppConfig 里的 MAX_RETRIES 改成 5",
                new Object[] {IntentClassifier.Kind.CODE_CHANGE, Boolean.TRUE});
        c.put("跑一下测试",
                new Object[] {IntentClassifier.Kind.OPS, Boolean.TRUE});
        c.put("帮我审查一下这个模块并保存到审查报告.md",
                new Object[] {IntentClassifier.Kind.REVIEW, Boolean.TRUE});
        return c;
    }

    // ------------------------------------------------------------------
    // 1. the DOMAIN accessor measures the DOMAIN axis and nothing else
    // ------------------------------------------------------------------

    @Test
    void theDomainAccessorMeasuresTheDomainAxis() {
        for (Map.Entry<String, Object[]> e : CORPUS.entrySet()) {
            IntentClassifier.Intent i = of(e.getKey());
            boolean domainSignal = i.kind() != IntentClassifier.Kind.UNCERTAIN;
            assertEquals(domainSignal, i.hasDomainSignal(),
                    "the domain accessor disagrees with the domain axis for: "
                            + e.getKey() + " ⇒ " + i.reason());
        }
    }

    @Test
    void theDomainAccessorIsFalseExactlyWhenTheKindIsUncertain() {
        // ★ THE MEASURED EDGE ★ a turn that got the write channel through
        // the CAPABILITY axis has no domain signal — the label says
        // UNCERTAIN, and the domain accessor must agree with the label.
        IntentClassifier.Intent capabilityOnly = of("帮我写一份 X 的设计稿");
        assertEquals(IntentClassifier.Kind.UNCERTAIN, capabilityOnly.kind());
        assertTrue(capabilityOnly.requestsWorkspaceChange(),
                "this turn is supposed to hold the write channel: "
                        + capabilityOnly.reason());
        assertFalse(capabilityOnly.hasDomainSignal(),
                "the domain accessor says the domain axis recognised something: "
                        + capabilityOnly.reason());
    }

    // ------------------------------------------------------------------
    // 2. the VERDICT accessor answers for a capability-only turn
    // ------------------------------------------------------------------

    @Test
    void theVerdictAccessorAnswersForATurnOnlyTheCapabilityAxisRecognised() {
        // ★ THE CASE THE LABEL CANNOT ANSWER ★ the kind says UNCERTAIN
        // ("未识别") while the very same turn holds the write channel — so
        // the label is not the answer to "was anything recognised?".
        IntentClassifier.Intent i = of("帮我写一份 X 的设计稿");
        assertFalse(i.hasDomainSignal(),
                "the domain axis must not have spoken for this turn: " + i.reason());
        assertTrue(i.requestsWorkspaceChange(),
                "the capability axis must have spoken for this turn: " + i.reason());
        assertTrue(i.isRecognized(),
                "the verdict-level answer must be YES: one of the two axes "
                        + "recognised something (the capability axis did)");
    }

    @Test
    void theVerdictAccessorIsFalseWhenNothingWasRecognised() {
        // ★ THE OTHER ANSWER ★ a turn with no signal at all: the verdict
        // accessor must say NO, not "yes because there is a verdict".
        IntentClassifier.Intent i = of("写一首关于秋天的打油诗");
        assertFalse(i.hasDomainSignal(), "the domain axis spoke: " + i.reason());
        assertFalse(i.requestsWorkspaceChange(),
                "the capability axis spoke: " + i.reason());
        assertFalse(i.isRecognized(),
                "nothing was recognised, so the verdict-level answer must be no: "
                        + i.reason());
    }

    @Test
    void theVerdictAccessorIsTrueWheneverEitherAxisSpoke() {
        for (Map.Entry<String, Object[]> e : CORPUS.entrySet()) {
            IntentClassifier.Intent i = of(e.getKey());
            boolean either = i.hasDomainSignal() || i.requestsWorkspaceChange();
            assertEquals(either, i.isRecognized(),
                    "the verdict accessor disagrees with the two axes for: "
                            + e.getKey() + " ⇒ " + i.reason());
        }
    }

    @Test
    void theVerdictAccessorAndTheDomainAccessorNeverDisagreeOnTheKind() {
        // ★ THE LABEL IS STILL THE LABEL ★ the domain accessor may not
        // answer what the KIND answers — a turn whose kind is recognised
        // must have a domain signal, always.
        for (Map.Entry<String, Object[]> e : CORPUS.entrySet()) {
            IntentClassifier.Intent i = of(e.getKey());
            if (i.kind() != IntentClassifier.Kind.UNCERTAIN) {
                assertTrue(i.hasDomainSignal(),
                        "a recognised kind without a domain signal: " + e.getKey());
            }
        }
    }

    // ------------------------------------------------------------------
    // 3. the old name is GONE
    // ------------------------------------------------------------------

    @Test
    void theOldNameIsGone() {
        // ★ MEASURED BY REFLECTION ★ a rename that leaves the old name
        // behind is TWO answers to one question — and the old name is the
        // one that over-claims ("confident" reads as the whole verdict).
        for (Method m : IntentClassifier.Intent.class.getDeclaredMethods()) {
            assertFalse("isConfident".equals(m.getName()),
                    "the old accessor is still there: " + m);
        }
    }

    @Test
    void theNewNamesAreThere() {
        boolean domain = false;
        boolean verdict = false;
        for (Method m : IntentClassifier.Intent.class.getDeclaredMethods()) {
            if ("hasDomainSignal".equals(m.getName())) domain = true;
            if ("isRecognized".equals(m.getName())) verdict = true;
        }
        assertTrue(domain, "the DOMAIN accessor is missing");
        assertTrue(verdict, "the VERDICT accessor is missing");
    }

    // ------------------------------------------------------------------
    // 4. the verdict did not move — this round renamed an accessor
    // ------------------------------------------------------------------

    @Test
    void theVerdictDidNotMove() {
        for (Map.Entry<String, Object[]> e : CORPUS.entrySet()) {
            IntentClassifier.Intent i = of(e.getKey());
            assertEquals(e.getValue()[0], i.kind(),
                    "the kind moved for: " + e.getKey() + " ⇒ " + i.reason());
            assertEquals(e.getValue()[1], i.requestsWorkspaceChange(),
                    "the capability moved for: " + e.getKey() + " ⇒ " + i.reason());
        }
    }

    @Test
    void anEmptyPromptIsStillUncertainAndUnrecognised() {
        // ★ THE EDGE ★ no prompt, no signal, no capability, and no
        // verdict-level answer either.
        IntentClassifier.Intent i = of("");
        assertEquals(IntentClassifier.Kind.UNCERTAIN, i.kind());
        assertFalse(i.hasDomainSignal());
        assertFalse(i.requestsWorkspaceChange());
        assertFalse(i.isRecognized());
    }
}
