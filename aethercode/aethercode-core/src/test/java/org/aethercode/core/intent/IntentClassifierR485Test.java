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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.aethercode.core.profile.Profile;
import org.aethercode.core.profile.ProfileRegistry;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R485: the DELIVERABLE'S FORM is a SECOND signal, independent of the
 * landing point.
 *
 * <h2>★ WHY THIS CLASS EXISTS ★</h2>
 * <p>The gap register's row 12 said the capability axis's escape hatch
 * demands that the user spell out WHERE the result goes:
 * {@code IntentClassifier.PERSIST_MARKERS} holds 27 markers and every one
 * of them is a LANDING-POINT word ("save to", "写入", "落盘").  So
 * "帮我写一份 X 的设计稿" ("write me a design doc for X") named no
 * destination, fell through to {@code Kind.UNCERTAIN}, and the read-only
 * {@code navigator} profile was chosen ⇒ ⇒ the write tool was pruned and
 * the user got the document in the chat instead of on disk.
 *
 * <p>★ THE FIX IS A SECOND SIGNAL, NOT A BIGGER TABLE ★ the landing point
 * answers "WHERE does the result go?"; the deliverable's form answers
 * "WHAT is the result?".  They are independent questions, so they get
 * independent tables: {@code PERSIST_MARKERS} and
 * {@code DELIVERABLE_ARTIFACTS}, side by side and never merged.
 *
 * <h2>★ EVERY RULE THAT GRANTS HAS A MIRROR THAT WITHHOLDS ★</h2>
 * <p>A classifier that only ever says "yes" would pass a one-sided test.
 * The mirrors below are the cases that must stay read-only: an
 * EXPLANATION of a design doc, a QUESTION about one, a document somebody
 * ELSE wrote, a plan somebody drafted, a lookup for official docs, and
 * R411's poem.
 */
class IntentClassifierR485Test {

    private static IntentClassifier.Intent of(String prompt) {
        return IntentClassifier.classify(prompt);
    }

    private static Tool tool(String name) {
        return org.aethercode.core.tool.Tools.build(new org.aethercode.core.tool.ToolDef(
                name, name, java.util.Map.of("type", "object", "properties", java.util.Map.of()),
                (input, ctx) -> CompletableFuture.completedFuture(
                        Tool.ToolResult.of("ok " + name))));
    }

    private static List<String> names(List<Tool> tools) {
        List<String> out = new ArrayList<>();
        for (Tool t : tools) out.add(t.name());
        return out;
    }

    private static List<Tool> pool() {
        return List.of(
                tool("file_read"),
                tool("file_write"),
                tool("file_edit"),
                tool("bash"),
                tool("glob"));
    }

    // ------------------------------------------------------------------
    // 1. the gap closes — a deliverable the user asks to be produced
    // ------------------------------------------------------------------

    @Test
    void aDesignDocRequestAsksForAChange() {
        // ★ THE MEASURED CASE ★ the register's own example.
        IntentClassifier.Intent i = of("帮我写一份 X 的设计稿");
        assertTrue(i.requestsWorkspaceChange(),
                "a design doc the user asked to be written is a file on disk: " + i.reason());
    }

    @Test
    void theDomainAxisIsUnchanged() {
        // ★ THE CAPABILITY AXIS IS ADDITIVE ★ it does not re-classify.
        // "写一份" is not in the domain axis's verb table, so the verdict
        // stays UNCERTAIN — a document is not code — while the capability
        // says yes.  ⇒ The two axes really are two axes.
        IntentClassifier.Intent i = of("帮我写一份 X 的设计稿");
        assertEquals(IntentClassifier.Kind.UNCERTAIN, i.kind(), i.reason());
    }

    @Test
    void theProfileEscalatesToTheProducer() {
        // ★ AND THE TOOL POOL FOLLOWS ★ the write channel is handed over,
        // so the posture is the one that says "this turn produces a file".
        IntentClassifier.Intent i = of("帮我写一份 X 的设计稿");
        Profile p = ProfileRegistry.forIntent(i);
        assertEquals(ProfileRegistry.PRODUCER, p);
        List<String> kept = names(ProfileRegistry.prune(pool(), p));
        assertTrue(kept.contains("file_write"),
                "the write tool was pruned from a turn that asked for a document: " + kept);
    }

    @Test
    void theOtherDeliverablesAskForAChangeToo() {
        // ★ THE TABLE IS NOT ONE WORD ★ the form is what matters.
        assertTrue(of("帮我写一份分析报告").requestsWorkspaceChange());
        assertTrue(of("帮我写一份 README").requestsWorkspaceChange());
        assertTrue(of("帮我写一份迁移计划").requestsWorkspaceChange());
        assertTrue(of("帮我总结一下这个仓库的架构并写一份架构文档")
                .requestsWorkspaceChange());
    }

    // ------------------------------------------------------------------
    // 2. the mirrors — the cases that must stay read-only
    // ------------------------------------------------------------------

    @Test
    void anExplanationOfADesignDocDoesNot() {
        // ★ THE MIRROR ★ the user asked for an EXPLANATION of the design
        // doc, not for the design doc.  The noun is there; the request to
        // PRODUCE it is not.
        IntentClassifier.Intent i = of("帮我解释一下设计稿的结构");
        assertFalse(i.requestsWorkspaceChange(),
                "an explanation of a document is not a request to write one: " + i.reason());
    }

    @Test
    void aQuestionAboutADesignDocDoesNot() {
        IntentClassifier.Intent i = of("设计稿应该包含哪些章节？");
        assertFalse(i.requestsWorkspaceChange(),
                "a question about a document is not a request to write one: " + i.reason());
    }

    @Test
    void aDocumentSomebodyElseWroteDoesNot() {
        // ★ THE MIRROR ★ "谁写的" (who wrote it) is the ATTRIBUTIVE use of
        // the verb: the document already exists and the user asks who
        // wrote it.  ⇒ A bare "写" would have read this as a request.
        IntentClassifier.Intent i = of("这个文档是谁写的");
        assertFalse(i.requestsWorkspaceChange(),
                "asking who wrote a document is not asking for one: " + i.reason());
    }

    @Test
    void aPlanSomebodyDraftedDoesNot() {
        // ★ THE MIRROR ★ the same shape with another production verb.
        IntentClassifier.Intent i = of("这个方案是谁起草的");
        assertFalse(i.requestsWorkspaceChange(),
                "asking who drafted a plan is not asking for one: " + i.reason());
    }

    @Test
    void aLookupForOfficialDocsDoesNot() {
        IntentClassifier.Intent i = of("帮我找一下 Spring Boot 4 的官方文档");
        assertFalse(i.requestsWorkspaceChange(),
                "looking for a document is not producing one: " + i.reason());
    }

    @Test
    void thePoemStaysInTheChat() {
        // ★ R411's MIRROR, still true ★ the poem IS the answer, so it needs
        // no file unless a destination is named.  ⇒ A short creative output
        // is not a deliverable.
        IntentClassifier.Intent i = of("写一首关于秋天的打油诗");
        assertFalse(i.requestsWorkspaceChange(),
                "a poem in the chat needs no write channel: " + i.reason());
    }

    @Test
    void thePoemWithADestinationStillAsksForAChange() {
        // ★ AND R411's MEASURED CASE STILL HOLDS ★ the landing point is a
        // signal of its own; this round did not weaken it.
        assertTrue(of("写一首关于秋天的打油诗，保存到 poem.txt")
                .requestsWorkspaceChange());
    }

    @Test
    void aPlainQuestionStillDoesNot() {
        assertFalse(of("解释一下 checkpoint 和 hook 的关系").requestsWorkspaceChange());
        assertFalse(of("介绍一下杭州西湖有哪些值得看的地方").requestsWorkspaceChange());
    }

    // ------------------------------------------------------------------
    // 3. the two signals are independent
    // ------------------------------------------------------------------

    @Test
    void theFormAndTheLandingPointAreTwoSignals() {
        // ★ THE DECISIVE PAIR ★ one clause apart, each clause carries a
        // different signal, and both grant the write channel.  If the
        // deliverable's form had been folded into the landing-point table,
        // one of these two would have stopped granting.
        IntentClassifier.Intent byForm = of("帮我写一份设计稿");
        IntentClassifier.Intent byLanding = of("写一首关于秋天的打油诗，保存到 poem.txt");
        assertTrue(byForm.requestsWorkspaceChange(),
                "the form alone grants it: " + byForm.reason());
        assertTrue(byLanding.requestsWorkspaceChange(),
                "the landing point alone grants it: " + byLanding.reason());
        // ★ AND THE DOMAIN IS UNCERTAIN FOR BOTH ★ neither of them is
        // code work; the capability axis is what differs.
        assertEquals(IntentClassifier.Kind.UNCERTAIN, byForm.kind());
        assertEquals(IntentClassifier.Kind.UNCERTAIN, byLanding.kind());
    }

    @Test
    void aCodeChangeIsStillACodeChange() {
        // ★ THE REGRESSION NET ★ the domain axis did not move.
        assertEquals(IntentClassifier.Kind.CODE_CHANGE,
                of("给 LruCache 加一个容量上限的字段").kind());
        assertEquals(IntentClassifier.Kind.CODE_CHANGE,
                of("把说明文档改成英文").kind());
        assertEquals(IntentClassifier.Kind.RESEARCH,
                of("查一下 Java 21 的虚拟线程").kind());
    }
}
