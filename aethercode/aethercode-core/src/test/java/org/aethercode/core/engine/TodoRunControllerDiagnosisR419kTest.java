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

import org.aethercode.core.app.AppState;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.stream.StreamEvent.DecisionOption;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419k (B1) — the controller must DIAGNOSE, not just ask.
 *
 * <h2>★ WHAT THIS PINS ★</h2>
 * <p>Pre-R419k the controller's only move was a synthetic user
 * message asking the model what to do, with no statement of <i>why</i>
 * the engine thought the model was stuck. The verdict carried a
 * step count and nothing else.
 *
 * <p>Now the verdict carries a typed diagnosis, and the engine
 * applies one of four named operations to its goal stack. These
 * tests drive the controller through the todo shapes that produce
 * each diagnosis.
 */
class TodoRunControllerDiagnosisR419kTest {

    private static ContentBlock.ToolUseBlock tool(String name) {
        return new ContentBlock.ToolUseBlock("id-" + System.nanoTime(), name, Map.of());
    }

    private static Map<String, Object> sub(String content, String status) {
        Map<String, Object> m = new HashMap<>();
        m.put("content", content);
        m.put("status", status);
        return m;
    }

    /** a top-level todo with the given sub-tasks. */
    private static AppState stateWith(String parent, Map<String, Object>... subs) {
        AppState s = new AppState("sess", Path.of("/tmp"));
        Map<String, Object> t = new HashMap<>();
        t.put("content", parent);
        t.put("status", "in_progress");
        if (subs.length > 0) t.put("subtasks", new ArrayList<>(List.of(subs)));
        s.setTodoList(new ArrayList<>(List.of(t)));
        return s;
    }

    private static TodoRunController.Verdict.AskLlm driveToAsk(
            TodoRunController c, AppState s, int steps) {
        TodoRunController.Verdict v = null;
        for (int i = 0; i < steps; i++) {
            v = c.check(List.of(tool("read")), List.of("read"), 0, s);
            if (v instanceof TodoRunController.Verdict.AskLlm) return (TodoRunController.Verdict.AskLlm) v;
        }
        return (TodoRunController.Verdict.AskLlm) v;
    }

    @Test
    void theVerdictCarriesADiagnosis() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("write the tests for auth", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertNotNull(ask.diagnosis(),
                "a verdict with no diagnosis is the pre-R419k free-text path");
        assertNotNull(ask.diagnosis().type());
        assertNotNull(ask.diagnosis().operation());
    }

    @Test
    void aDriftedSubGoalIsDiagnosedAsWrongSubgoal() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("rewrite the postgres driver", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.WRONG_SUBGOAL, ask.diagnosis().type());
        assertEquals(GoalStack.Operation.BACKTRACK_TO_PARENT, ask.diagnosis().operation());
    }

    @Test
    void anUnmetPredecessorIsDiagnosedAsMissingPrecondition() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("set up the test fixture", "pending"),
                sub("write the tests for auth", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.MISSING_PRECONDITION, ask.diagnosis().type());
        assertEquals(GoalStack.Operation.PUSH, ask.diagnosis().operation());
        assertTrue(ask.diagnosis().reason().contains("set up the test fixture"),
                "the reason must name the missing precondition");
    }

    @Test
    void aFinishedPredecessorIsNotAMissingPrecondition() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("set up the test fixture", "completed"),
                sub("write the tests for auth", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.NONE, ask.diagnosis().type());
        assertEquals(GoalStack.Operation.RETRY, ask.diagnosis().operation());
    }

    @Test
    void aRepeatedlyRetriedGoalIsDiagnosedAsWrongDecomposition() {
        TodoRunController c = new TodoRunController(2, 5, 50);
        AppState s = stateWith("finish the auth module",
                sub("write the tests for auth", "in_progress"));

        // first intervention: the goal is fine, just slow
        TodoRunController.Verdict.AskLlm first = driveToAsk(c, s, 3);
        assertEquals(GoalStack.FailureType.NONE, first.diagnosis().type());

        // the threshold was bumped, so drive to the next intervention
        TodoRunController.Verdict.AskLlm second = driveToAsk(c, s, 6);
        assertEquals(GoalStack.FailureType.NONE, second.diagnosis().type(),
                "one retry is not yet a decomposition problem");

        // the third intervention: the same goal, retried again and again
        TodoRunController.Verdict.AskLlm third = driveToAsk(c, s, 12);
        assertEquals(GoalStack.FailureType.WRONG_DECOMPOSITION, third.diagnosis().type());
        assertEquals(GoalStack.Operation.POP, third.diagnosis().operation(),
                "the decomposition LAYER is what is wrong — the layer comes off so the parent re-plans it");
    }

    @Test
    void theGoalStackTracksTheActiveGoal() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("write the tests for auth", "in_progress"));

        c.check(List.of(tool("read")), List.of("read"), 0, s);

        assertEquals(2, c.goalStack().depth());
        assertEquals("finish the auth module", c.goalStack().terminal().goal());
        assertEquals("write the tests for auth", c.goalStack().current().goal());
    }

    @Test
    void theLegacyPlanShapeStillWorks() {
        // no subtasks[] — the top-level todo is both the active goal
        // and the terminal goal, so nothing can be misaligned.
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = new AppState("sess", Path.of("/tmp"));
        Map<String, Object> t = new HashMap<>();
        t.put("content", "do the thing");
        t.put("status", "in_progress");
        s.setTodoList(new ArrayList<>(List.of(t)));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertNotNull(ask.diagnosis());
        assertEquals(GoalStack.FailureType.NONE, ask.diagnosis().type());
    }

    @Test
    void thePromptLeadsWithTheDiagnosis() {
        GoalStack.Diagnosis d = new GoalStack.Diagnosis(
                GoalStack.FailureType.WRONG_SUBGOAL,
                GoalStack.Operation.BACKTRACK_TO_PARENT,
                "shares no term with its parent");
        String prompt = TodoRunController.buildAskLlmPrompt(
                "sub:rewrite the database", 35, 30, 60, d);

        assertTrue(prompt.contains("WRONG_SUBGOAL"), "the diagnosis must be in the prompt");
        assertTrue(prompt.contains("BACKTRACK_TO_PARENT"), "and the recommended operation");
        assertTrue(prompt.contains("shares no term"), "and the reason");
        assertTrue(prompt.indexOf("Diagnosis:") < prompt.indexOf("Decide what to do"),
                "the diagnosis comes FIRST — the model must know why before it is asked what to do");
        // the A/B/C/D menu is still there — it is the wire contract.
        assertTrue(prompt.contains("(A)"));
        assertTrue(prompt.contains("(D)"));
    }

    @Test
    void theOldPromptShapeStillWorks() {
        String prompt = TodoRunController.buildAskLlmPrompt("the goal", 35, 30, 60);
        assertTrue(prompt.contains("the goal"));
        assertTrue(prompt.contains("35"));
        assertTrue(prompt.contains("(A)"));
    }

    @Test
    void theAwaitUserVerdictCarriesTheDiagnosis() {
        TodoRunController c = new TodoRunController(2, 5, 1);
        AppState s = stateWith("finish the auth module",
                sub("write the tests for auth", "in_progress"));

        TodoRunController.Verdict v = null;
        for (int i = 0; i < 30; i++) {
            v = c.check(List.of(tool("read")), List.of("read"), 0, s);
            if (v instanceof TodoRunController.Verdict.AwaitUser) break;
        }
        TodoRunController.Verdict.AwaitUser au =
                (TodoRunController.Verdict.AwaitUser) v;
        assertNotNull(au.diagnosis(), "the escalation must say WHY it escalated");
    }

    // ------------------------------------------------------------------
    // the bridge from the typed failure to the choice the model makes
    // ------------------------------------------------------------------

    @Test
    void everyDiagnosisPointsAtAnOptionTheModelCanActuallyPick() {
        // ★ THE ENGINE'S OPERATION NAMES ARE NOT IN THE MENU ★ the
        // model is told "engine action: BACKTRACK_TO_PARENT" and then
        // asked to pick one of A/B/C/D. Without a bridge the model has
        // to translate — and a model that translates wrong picks the
        // wrong action, which is the guessing the typed diagnosis
        // exists to remove.
        for (GoalStack.FailureType type : GoalStack.FailureType.values()) {
            GoalStack.Diagnosis d = new GoalStack.Diagnosis(
                    type,
                    type == GoalStack.FailureType.NONE
                            ? GoalStack.Operation.RETRY
                            : GoalStack.Operation.PUSH,
                    "because");
            String prompt = TodoRunController.buildAskLlmPrompt(
                    "sub:write the tests", 35, 30, 60, d);

            String line = null;
            for (String l : prompt.split("\n")) {
                if (l.contains("Recommended option:")) { line = l; break; }
            }
            assertNotNull(line, "every diagnosis must recommend an option: " + type);

            DecisionOption match = null;
            for (DecisionOption o : TodoRunController.defaultDecisionOptions()) {
                if (line.contains("(" + o.letter() + ")")) { match = o; break; }
            }
            assertNotNull(match,
                    "the recommended letter must be one of the menu's letters: " + line);
            assertTrue(line.contains(match.label()),
                    "the recommendation must quote the menu's own wording, so the model sees one "
                            + "vocabulary and not two: " + line);
        }
    }

    @Test
    void anOperationTheEngineCannotCarryOutIsReported() {
        // ★ A SWALLOWED REFUSAL IS A SUMMARY THAT LIES ★ the goal
        // stack refuses to grow past its bound; the engine must say
        // so, because "we pushed the missing precondition" would be a
        // recovery that did not happen.
        TodoRunController c = new TodoRunController(2, 5, 50);
        AppState s = stateWith("finish the auth module",
                sub("set up the test fixture", "pending"),
                sub("write the tests for auth", "in_progress"));

        List<TodoRunController.Verdict.AskLlm> asks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            TodoRunController.Verdict v = c.check(List.of(tool("read")), List.of("read"), 0, s);
            if (v instanceof TodoRunController.Verdict.AskLlm ask) asks.add(ask);
        }

        assertTrue(asks.size() >= 3,
                "the goal is stuck, so the engine intervenes repeatedly (saw " + asks.size() + ")");
        assertEquals(GoalStack.FailureType.MISSING_PRECONDITION,
                asks.get(0).diagnosis().type());
        assertTrue(asks.get(2).summary().contains("bound"),
                "the stack refused the push and the summary must say so: " + asks.get(2).summary());
    }
}
