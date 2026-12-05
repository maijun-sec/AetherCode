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

package org.aethercode.core.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419k (B1) — the bounded goal stack and the typed failure
 * attribution.
 *
 * <h2>★ WHAT THIS PINS ★</h2>
 * <p>Before this the engine's only recovery from a stuck sub-task was
 * a synthetic <b>user message</b> asking the model what to do —
 * recovery as free text. Free text cannot be acted on by the engine
 * and cannot be counted; the model had to guess why it was stuck.
 *
 * <p>These tests pin the explicit control state that replaced it: a
 * bounded stack of goals, two checks, a typed failure, and one of four
 * named operations.
 */
class GoalStackR419kTest {

    // ------------------------------------------------------------------
    // the stack
    // ------------------------------------------------------------------

    @Test
    void theStackMirrorsTheGoalChain() {
        GoalStack s = new GoalStack();
        assertTrue(s.sync("write the tests", "finish the auth module"));

        assertEquals(2, s.depth());
        assertEquals("finish the auth module", s.terminal().goal());
        assertEquals("write the tests", s.current().goal());
    }

    @Test
    void aGoalWithoutAParentIsTheWholeStack() {
        GoalStack s = new GoalStack();
        assertTrue(s.sync("do the thing", ""));
        assertEquals(1, s.depth());
        assertEquals("do the thing", s.terminal().goal());
        assertEquals("do the thing", s.current().goal());
    }

    @Test
    void theStackRefusesToGrowPastItsBound() {
        GoalStack s = new GoalStack(3);
        s.sync("a", "b");
        assertTrue(s.push("c", "a"));
        assertEquals(3, s.depth());
        assertFalse(s.push("d", "a"),
                "the bound is the point — an unbounded stack is how a runaway decomposition hides");
        assertEquals(3, s.depth());
    }

    @Test
    void popFallsBackToTheParentButNeverPastTheTerminalGoal() {
        GoalStack s = new GoalStack();
        s.sync("child", "parent");

        assertNotNull(s.pop());
        assertEquals("parent", s.current().goal());
        assertNull(s.pop(), "the terminal goal is never popped away");
        assertEquals(1, s.depth());
    }

    @Test
    void backtrackResetsTheParentRetryCount() {
        GoalStack s = new GoalStack();
        s.sync("child", "parent");
        s.retry();
        s.retry();
        assertEquals(2, s.current().retries());

        assertTrue(s.backtrackToParent());
        assertEquals("parent", s.current().goal());
        assertEquals(0, s.current().retries(),
                "a backtrack is a fresh look at the parent, not a continuation of the stuck state");
    }

    @Test
    void theRetryCounterIsPerGoal() {
        GoalStack s = new GoalStack();
        s.sync("child", "parent");
        s.retry();
        assertEquals(1, s.retriesOnCurrent());
        s.sync("other", "parent");
        assertEquals(0, s.retriesOnCurrent(),
                "a different goal starts its own retry count");
    }

    // ------------------------------------------------------------------
    // the alignment check
    // ------------------------------------------------------------------

    @Test
    void aGoalThatSharesTheVocabularyOfItsParentIsAligned() {
        GoalStack.Alignment a = GoalStack.alignment(
                "write the tests for module XX", "finish module XX");
        assertTrue(a.aligned());
        assertFalse(a.reason().isBlank());
    }

    @Test
    void aGoalThatDriftedIsNotAligned() {
        GoalStack.Alignment a = GoalStack.alignment(
                "rewrite the database driver", "finish module XX");
        assertFalse(a.aligned());
        assertTrue(a.reason().contains("no term"),
                "the reason must say WHY, not just that it failed");
    }

    @Test
    void theAlignmentCheckWorksInChinese() {
        // ★ THE POINT OF THIS TEST ★ a Han run has no spaces, so a
        // naive splitter produces no usable tokens and the check
        // passes for EVERY pair — a gate that cannot fail is not a
        // gate. The bigram tokeniser is what makes the check real
        // in the language this product is used in.
        assertTrue(GoalStack.terms("完成模块的测试").size() > 0,
                "a Chinese goal must produce terms at all");

        GoalStack.Alignment aligned = GoalStack.alignment("写模块的测试", "完成模块的测试");
        assertTrue(aligned.aligned(), "these two share 模块 / 的测 / 测试");

        GoalStack.Alignment drifted = GoalStack.alignment("重构数据库", "完成模块的测试");
        assertFalse(drifted.aligned(),
                "a Chinese goal that drifted must be caught too");
    }

    @Test
    void aGoalComparedWithItselfIsAligned() {
        assertTrue(GoalStack.alignment("same", "same").aligned());
    }

    @Test
    void anEmptyGoalIsNotJudged() {
        assertTrue(GoalStack.alignment("", "parent").aligned());
        assertTrue(GoalStack.alignment("child", "").aligned());
    }

    // ------------------------------------------------------------------
    // the readiness check
    // ------------------------------------------------------------------

    @Test
    void readinessIsTrueWhenNothingIsMissing() {
        GoalStack.Readiness r = GoalStack.readiness(List.of());
        assertTrue(r.ready());
        assertTrue(GoalStack.readiness(null).ready());
    }

    @Test
    void readinessNamesTheUnmetPreconditions() {
        GoalStack.Readiness r = GoalStack.readiness(List.of("set up the fixture"));
        assertFalse(r.ready());
        assertTrue(r.reason().contains("set up the fixture"));
    }

    // ------------------------------------------------------------------
    // the typed diagnosis
    // ------------------------------------------------------------------

    @Test
    void aDriftedGoalIsDiagnosedAsWrongSubgoalAndBacktracked() {
        GoalStack.Diagnosis d = GoalStack.diagnose(
                GoalStack.alignment("rewrite the database", "finish module XX"),
                GoalStack.readiness(List.of()),
                0);
        assertEquals(GoalStack.FailureType.WRONG_SUBGOAL, d.type());
        assertEquals(GoalStack.Operation.BACKTRACK_TO_PARENT, d.operation());
    }

    @Test
    void anUnmetPreconditionIsDiagnosedAsMissingPreconditionAndPushed() {
        // ★ THE GOALS MUST ACTUALLY SHARE VOCABULARY ★ the alignment
        // check drops the English stopwords, so "write the tests" and
        // "finish the module" share NOTHING and the pair is (rightly)
        // judged as a drifted goal. A missing precondition is a
        // different failure: the goal is a legitimate sub-goal of the
        // goal it serves, it just cannot start yet.
        GoalStack.Diagnosis d = GoalStack.diagnose(
                GoalStack.alignment("write the auth tests", "finish the auth module"),
                GoalStack.readiness(List.of("set up the fixture")),
                0);
        assertEquals(GoalStack.FailureType.MISSING_PRECONDITION, d.type());
        assertEquals(GoalStack.Operation.PUSH, d.operation());
    }

    @Test
    void aRepeatedlyRetriedGoalIsDiagnosedAsWrongDecomposition() {
        GoalStack.Diagnosis d = GoalStack.diagnose(
                GoalStack.alignment("write the auth tests", "finish the auth module"),
                GoalStack.readiness(List.of()),
                2);
        assertEquals(GoalStack.FailureType.WRONG_DECOMPOSITION, d.type());
        assertEquals(GoalStack.Operation.POP, d.operation(),
                "the decomposition LAYER is what is wrong — the layer comes off so the parent re-plans it");
        assertTrue(d.reason().contains("2"), "the reason carries the count");
    }

    @Test
    void aGoalThatIsSimplySlowIsRetried() {
        GoalStack.Diagnosis d = GoalStack.diagnose(
                GoalStack.alignment("write the auth tests", "finish the auth module"),
                GoalStack.readiness(List.of()),
                0);
        assertEquals(GoalStack.FailureType.NONE, d.type());
        assertEquals(GoalStack.Operation.RETRY, d.operation());
    }

    @Test
    void theDiagnosisDescribesItselfInOneLine() {
        GoalStack.Diagnosis d = GoalStack.diagnose(
                GoalStack.alignment("rewrite the database", "finish module XX"),
                GoalStack.readiness(List.of()),
                0);
        assertTrue(d.describe().contains("WRONG_SUBGOAL"));
        assertTrue(d.describe().contains("BACKTRACK_TO_PARENT"));
    }

    @Test
    void everyOneOfTheFourOperationsIsReachable() {
        // ★ A DOCUMENTED OPERATION THE ENGINE CAN NEVER BE TOLD TO DO
        // IS DEAD CODE ★ the paper names four operations; an earlier
        // draft mapped both "missing precondition" and "wrong
        // decomposition" to PUSH, which left POP unreachable. This
        // pins the one-to-one mapping.
        GoalStack.Alignment aligned =
                GoalStack.alignment("write the auth tests", "finish the auth module");
        GoalStack.Alignment drifted =
                GoalStack.alignment("rewrite the database", "finish module XX");

        assertEquals(GoalStack.Operation.PUSH, GoalStack.diagnose(
                aligned, GoalStack.readiness(List.of("set up the fixture")), 0).operation());
        assertEquals(GoalStack.Operation.BACKTRACK_TO_PARENT, GoalStack.diagnose(
                drifted, GoalStack.readiness(List.of()), 0).operation());
        assertEquals(GoalStack.Operation.POP, GoalStack.diagnose(
                aligned, GoalStack.readiness(List.of()), 2).operation());
        assertEquals(GoalStack.Operation.RETRY, GoalStack.diagnose(
                aligned, GoalStack.readiness(List.of()), 0).operation());

        long distinct = java.util.stream.Stream.of(
                        GoalStack.Operation.PUSH, GoalStack.Operation.POP,
                        GoalStack.Operation.RETRY, GoalStack.Operation.BACKTRACK_TO_PARENT)
                .distinct().count();
        assertEquals(4, distinct, "the paper's four operations are four");
    }
}
