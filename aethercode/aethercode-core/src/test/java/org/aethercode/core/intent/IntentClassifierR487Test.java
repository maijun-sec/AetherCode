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

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R487: the PUBLISHED REASON names every axis that spoke.
 *
 * <h2>★ THE GAP THIS CLASS EXISTS FOR ★</h2>
 * <p>The gap register's row 143 said the verdict's REASON names only the
 * DOMAIN axis: {@code IntentClassifier.classify} filled
 * {@code Intent.reason} with the domain's own reason, and the CAPABILITY
 * axis contributed a bare boolean.
 *
 * <p>⇒ So a turn that got the write channel THROUGH the capability axis
 * ("帮我写一份 X 的设计稿") published the domain's reason — <b>"no intent
 * signal"</b> — while the very same turn held the write tools, and BOTH
 * the reason and the posture were on the wire ({@code getState} and the
 * {@code run_start} frame).
 *
 * <p>⇒ That is the R413 family again (the text says one thing, the
 * structure says another) — only this time the text that lied was the
 * verdict's own reason.
 *
 * <h2>★ WHAT THIS CLASS PINS, AND WHAT IT DOES NOT ★</h2>
 * <p>★ THIS CLASS PINS THE MEANING, NOT THE WORDING ★ the reason is
 * PROSE that the user reads, so a test that pinned its exact spelling
 * would be a pin on a copy. ⇒ The assertions below ask "does the reason
 * name the signal that fired?" and "does it still carry the clause of a
 * turn that recognised nothing?" — and they get those clauses FROM THE
 * CLASSIFIER, never from a literal typed here.
 *
 * <p>★ THE SHAPE IS PINNED BY THE GATE ★
 * {@code scripts/check-verdict-reason.py} measures the composition
 * itself (one place, one join, the no-signal clause dropped) — and the
 * Java module's tests are not in the gate manifest, so an invariant only
 * they know about is an invariant the fast gates cannot see.
 *
 * <ul>
 *   <li>the reason names the capability signal when the capability axis
 *       granted the write channel;</li>
 *   <li>★ <b>the no-signal clause never ships next to a grant</b> — that
 *       is the sentence that contradicted the tools;</li>
 *   <li>a turn the capability axis did NOT grant publishes no
 *       capability signal at all;</li>
 *   <li>★ <b>the verdict did not move</b> — the same prompts still
 *       classify to the same kind and the same capability answer. This
 *       round changed the WORDS, not the DECISION;</li>
 *   <li>the domain axis is untouched.</li>
 * </ul>
 */
class IntentClassifierR487Test {

    private static IntentClassifier.Intent of(String prompt) {
        return IntentClassifier.classify(prompt);
    }

    /**
     * ★ THE CLAUSE OF A TURN THAT RECOGNISED NOTHING ★ taken from the
     * classifier itself, not typed here — so this test pins the MEANING
     * of the no-signal clause, not its spelling.
     */
    private static String noSignalClause() {
        return of("写一首关于秋天的打油诗").reason();
    }

    /** the signals the capability axis names when it fires. */
    private static final String[] CAPABILITY_SIGNALS = {
            "设计稿", "写一份", "保存到", "修一下"};

    // ------------------------------------------------------------------
    // 1. the gap closes — the reason names the capability signal
    // ------------------------------------------------------------------

    @Test
    void theReasonNamesTheCapabilitySignal() {
        // ★ THE MEASURED CASE ★ the register's own example: the turn that
        // got the write channel through the capability axis.
        IntentClassifier.Intent i = of("帮我写一份 X 的设计稿");
        assertTrue(i.requestsWorkspaceChange(),
                "the turn still holds the write channel: " + i.reason());
        assertTrue(i.reason().contains("设计稿"),
                "the reason does not name the artefact the user asked for: "
                        + i.reason());
        assertTrue(i.reason().contains("写一份"),
                "the reason does not name the verb that asked for it: "
                        + i.reason());
    }

    @Test
    void theNoSignalClauseNeverShipsNextToAGrant() {
        // ★ THE SENTENCE THAT LIED ★ the no-signal clause is TRUE while
        // nothing was recognised.  Next to a write channel it is the
        // opposite of the truth, and it was published.
        String noSignal = noSignalClause();
        assertFalse(noSignal.isBlank(),
                "the no-signal clause must not be blank");
        for (String p : new String[] {
                "帮我写一份 X 的设计稿",
                "写一首关于秋天的打油诗，保存到 poem.txt",
                "这个不生效，帮我修一下",
                "帮我审查一下这个模块并保存到审查报告.md"}) {
            IntentClassifier.Intent i = of(p);
            assertTrue(i.requestsWorkspaceChange(),
                    "this turn is supposed to hold the write channel: " + p);
            assertFalse(i.reason().contains(noSignal),
                    "the reason still says nothing was recognised while this "
                            + "turn holds the write tools: " + p + " ⇒ "
                            + i.reason());
        }
    }

    @Test
    void theLandingPointCaseNamesItsSignalToo() {
        // ★ R411's measured case ★ a poem saved to a file: the domain axis
        // had no signal for it either, and the reason used to be the same
        // two words.
        IntentClassifier.Intent i = of("写一首关于秋天的打油诗，保存到 poem.txt");
        assertTrue(i.requestsWorkspaceChange(),
                "the turn still holds the write channel: " + i.reason());
        assertTrue(i.reason().contains("保存到"),
                "the reason does not name the landing point: " + i.reason());
        assertFalse(i.reason().contains(noSignalClause()),
                "the reason still says nothing was recognised: " + i.reason());
    }

    @Test
    void aDomainSignalAndACapabilitySignalBothAppear() {
        // ★ BOTH AXES SPOKE ★ the domain named the symptom, the capability
        // named the action.  ⇒ The reason carries BOTH, in that order.
        IntentClassifier.Intent i = of("这个不生效，帮我修一下");
        assertTrue(i.requestsWorkspaceChange(),
                "the fix request lost the write channel: " + i.reason());
        assertTrue(i.reason().contains("不生效"),
                "the domain's signal is missing: " + i.reason());
        assertTrue(i.reason().contains("修一下"),
                "the capability's signal is missing: " + i.reason());
        assertTrue(i.reason().indexOf("不生效") < i.reason().indexOf("修一下"),
                "the domain's clause must come first: " + i.reason());
    }

    @Test
    void aReviewThatLandsAFileCarriesBothClauses() {
        // ★ AND THE OTHER DOMAIN ★ a review is not a diagnosis, but the
        // same shape: a domain signal plus a capability signal.
        IntentClassifier.Intent i = of("帮我审查一下这个模块并保存到审查报告.md");
        assertTrue(i.requestsWorkspaceChange(),
                "the review that lands a file lost the write channel: " + i.reason());
        assertTrue(i.reason().contains("审查"),
                "the domain's signal is missing: " + i.reason());
        assertTrue(i.reason().contains("保存到"),
                "the capability's signal is missing: " + i.reason());
    }

    // ------------------------------------------------------------------
    // 2. the mirrors — the reasons that must NOT change
    // ------------------------------------------------------------------

    @Test
    void aTurnWithoutTheWriteChannelNamesNoSignal() {
        // ★ NO PHANTOM SIGNAL ★ the capability axis said nothing, so the
        // reason must not name a signal that never fired.
        IntentClassifier.Intent i = of("解释一下 checkpoint 和 hook 的关系");
        assertFalse(i.requestsWorkspaceChange(),
                "a concept question must not hold the write channel: " + i.reason());
        for (String signal : CAPABILITY_SIGNALS) {
            assertFalse(i.reason().contains(signal),
                    "the reason names a signal that never fired (" + signal
                            + "): " + i.reason());
        }
    }

    @Test
    void everyTurnThatRecognisedNothingPublishesTheSameClause() {
        // ★ ONE CLAUSE, NOT A FAMILY OF COPIES ★ two turns that recognised
        // nothing must publish the SAME reason — otherwise "nothing was
        // recognised" would be spelled differently from turn to turn.
        String a = of("写一首关于秋天的打油诗").reason();
        String b = of("帮我解释一下设计稿的结构").reason();
        assertEquals(a, b,
                "two turns that recognised nothing must publish the same "
                        + "reason: " + a + " / " + b);
        assertFalse(a.isBlank(), "the no-signal clause must not be blank");
    }

    @Test
    void aCodeChangeNamesOnlyTheDomainSignal() {
        // ★ THE DOMAIN ALREADY SAYS "CHANGE" ★ the capability axis had
        // nothing to add, so the reason names the domain's signal ALONE.
        IntentClassifier.Intent i = of("实现一个 LRU 缓存模块");
        assertEquals(IntentClassifier.Kind.CODE_CHANGE, i.kind());
        assertTrue(i.reason().contains("实现"),
                "the domain's signal is missing: " + i.reason());
        for (String signal : CAPABILITY_SIGNALS) {
            assertFalse(i.reason().contains(signal),
                    "the reason names a capability signal that never fired ("
                            + signal + "): " + i.reason());
        }
    }

    @Test
    void theMirrorsOfTheDeliverableRuleStillSayNoSignal() {
        // ★ R485's six mirrors still say the same thing ★ an explanation
        // of a document, a question about one, a document somebody else
        // wrote, a plan somebody drafted, a lookup for official docs.
        for (String p : new String[] {
                "帮我解释一下设计稿的结构",
                "设计稿应该包含哪些章节？",
                "这个文档是谁写的",
                "这个方案是谁起草的",
                "帮我找一下 Spring Boot 4 的官方文档"}) {
            IntentClassifier.Intent i = of(p);
            assertFalse(i.requestsWorkspaceChange(),
                    "a mirror must not hold the write channel: " + p);
            assertFalse(i.reason().contains("写一份"),
                    "a mirror grew a capability signal: " + p + " ⇒ " + i.reason());
            assertFalse(i.reason().contains("保存到"),
                    "a mirror grew a capability signal: " + p + " ⇒ " + i.reason());
        }
    }

    // ------------------------------------------------------------------
    // 3. the verdict did not move — this round changed the WORDS
    // ------------------------------------------------------------------

    @Test
    void theVerdictDidNotMove() {
        // ★ THE WHOLE POINT ★ the reason is published; the DECISION is
        // not.  ⇒ Every prompt below still classifies to the same kind
        // and answers the same capability question as before this round.
        Map<String, Object[]> corpus = new LinkedHashMap<>();
        corpus.put("帮我写一份 X 的设计稿",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.TRUE});
        corpus.put("写一首关于秋天的打油诗，保存到 poem.txt",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.TRUE});
        corpus.put("写一首关于秋天的打油诗",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        corpus.put("帮我解释一下设计稿的结构",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        corpus.put("设计稿应该包含哪些章节？",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        corpus.put("这个文档是谁写的",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        corpus.put("这个方案是谁起草的",
                new Object[] {IntentClassifier.Kind.UNCERTAIN, Boolean.FALSE});
        corpus.put("帮我找一下 Spring Boot 4 的官方文档",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        corpus.put("解释一下 checkpoint 和 hook 的关系",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        corpus.put("查一下 Java 21 的虚拟线程",
                new Object[] {IntentClassifier.Kind.RESEARCH, Boolean.FALSE});
        corpus.put("这个不生效，帮我修一下",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.TRUE});
        corpus.put("订单接口偶发超时，帮我定位一下原因",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.FALSE});
        corpus.put("帮我复现一下这个偶发超时",
                new Object[] {IntentClassifier.Kind.DIAGNOSE, Boolean.TRUE});
        corpus.put("实现一个 LRU 缓存模块",
                new Object[] {IntentClassifier.Kind.CODE_CHANGE, Boolean.TRUE});
        corpus.put("把 AppConfig 里的 MAX_RETRIES 改成 5",
                new Object[] {IntentClassifier.Kind.CODE_CHANGE, Boolean.TRUE});
        corpus.put("跑一下测试",
                new Object[] {IntentClassifier.Kind.OPS, Boolean.TRUE});
        corpus.put("帮我审查一下这个模块并保存到审查报告.md",
                new Object[] {IntentClassifier.Kind.REVIEW, Boolean.TRUE});

        for (Map.Entry<String, Object[]> e : corpus.entrySet()) {
            IntentClassifier.Intent i = of(e.getKey());
            assertEquals(e.getValue()[0], i.kind(),
                    "the kind moved for: " + e.getKey() + " ⇒ " + i.reason());
            assertEquals(e.getValue()[1], i.requestsWorkspaceChange(),
                    "the capability moved for: " + e.getKey() + " ⇒ " + i.reason());
        }
    }

    @Test
    void everyReasonIsUsable() {
        // ★ THE REASON IS PUBLISHED ★ it is shown to the user, so it may
        // not be blank, and it may not be a copy of the label.
        for (String p : new String[] {
                "帮我写一份 X 的设计稿",
                "实现一个 LRU 缓存模块",
                "解释一下 checkpoint 和 hook 的关系",
                "写一首关于秋天的打油诗",
                "这个不生效，帮我修一下"}) {
            IntentClassifier.Intent i = of(p);
            assertTrue(i.reason() != null && !i.reason().isBlank(),
                    "the reason is blank for: " + p);
            assertNotEquals(i.label(), i.reason(),
                    "the reason is a copy of the label for: " + p);
        }
    }

    @Test
    void anEmptyPromptIsStillUncertain() {
        // ★ THE EDGE ★ no prompt, no signal, and no capability either.
        IntentClassifier.Intent i = of("");
        assertEquals(IntentClassifier.Kind.UNCERTAIN, i.kind());
        assertFalse(i.requestsWorkspaceChange());
        assertTrue(i.reason() != null && !i.reason().isBlank(),
                "the reason is blank for the empty prompt");
    }
}
