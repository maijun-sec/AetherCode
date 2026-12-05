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
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419l (B2) — the readiness check reads the DECLARED dependencies.
 *
 * <h2>★ WHAT THIS PINS ★</h2>
 * <p>R419k made the readiness check positional: "a sub-task that sits
 * above the active one and has not finished is a missing
 * precondition". That is a <i>guess</i> — list order is not
 * dependency. B2 gives the model a way to say what it actually means
 * ("this one waits for that one"), and when it does, the declared
 * edges win.
 *
 * <p>The positional guess stays as the fallback, because every plan
 * written before B2 has no edges at all.
 */
class TodoRunControllerDependencyR419lTest {

    private static ContentBlock.ToolUseBlock tool(String name) {
        return new ContentBlock.ToolUseBlock("id-" + System.nanoTime(), name, Map.of());
    }

    private static Map<String, Object> sub(String id, String content, String status,
                                           String... deps) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        if (deps.length > 0) m.put("depends_on", List.of(deps));
        return m;
    }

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
            if (v instanceof TodoRunController.Verdict.AskLlm) {
                return (TodoRunController.Verdict.AskLlm) v;
            }
        }
        return (TodoRunController.Verdict.AskLlm) v;
    }

    @Test
    void aDeclaredDependencyThatHasNotRunIsAMissingPrecondition() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("a", "write the auth code", "pending"),
                sub("b", "write the tests for auth", "in_progress", "a"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertNotNull(ask.diagnosis());
        assertEquals(GoalStack.FailureType.MISSING_PRECONDITION, ask.diagnosis().type(),
                "\"b\" waits for \"a\", and \"a\" has not run");
        assertEquals(GoalStack.Operation.PUSH, ask.diagnosis().operation());
        assertTrue(ask.diagnosis().reason().contains("write the auth code"),
                "the reason must name the dependency, not just the id: " + ask.diagnosis().reason());
    }

    @Test
    void aDeclaredDependencyThatHasRunIsNotAMissingPrecondition() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("a", "write the auth code", "completed"),
                sub("b", "write the tests for auth", "in_progress", "a"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.NONE, ask.diagnosis().type());
        assertEquals(GoalStack.Operation.RETRY, ask.diagnosis().operation());
    }

    @Test
    void theDeclaredDependenciesWinOverTheListOrder() {
        // ★ THE POINT OF THIS TEST ★ "a" is pending and sits ABOVE
        // "b" in the list — the positional guess would call it a
        // missing precondition. But "b" declares that it waits for
        // "c", which HAS run. The declared edge is what the model
        // meant, so the declared edge wins.
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("a", "write the auth code", "pending"),
                sub("b", "write the tests for auth", "in_progress", "c"),
                sub("c", "set up the fixture", "completed"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.NONE, ask.diagnosis().type(),
                "the declared dependency has run, so nothing is missing");
    }

    @Test
    void aPlanWithoutDeclaredDependenciesStillUsesThePositionalGuess() {
        // ★ BACKWARD COMPATIBILITY ★ every plan written before B2
        // has no edges; the positional behaviour must survive it.
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("a", "write the auth code", "pending"),
                sub("b", "write the tests for auth", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.MISSING_PRECONDITION, ask.diagnosis().type());
    }

    @Test
    void aSubTaskThatDependsOnNothingIsReady() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = stateWith("finish the auth module",
                sub("b", "write the tests for auth", "in_progress"));

        TodoRunController.Verdict.AskLlm ask = driveToAsk(c, s, 3);

        assertEquals(GoalStack.FailureType.NONE, ask.diagnosis().type(),
                "a sub-task with no edges is unconstrained");
    }
}
