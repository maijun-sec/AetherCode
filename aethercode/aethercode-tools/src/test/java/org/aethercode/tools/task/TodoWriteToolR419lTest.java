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

package org.aethercode.tools.task;

import org.aethercode.core.app.AppState;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419l (B2) — the todo SCHEMA carries the acceptance criteria and
 * the dependencies, and the plan is CHECKED before it is stored.
 *
 * <h2>★ WHAT THIS PINS ★</h2>
 * <p>Two things, and the second is the one that matters:
 * <ul>
 *   <li>the schema offers {@code acceptance} and {@code depends_on},
 *       and what the model writes survives into the stored list;</li>
 *   <li>an illegal plan is <b>rejected</b> — not stored with a
 *       warning. A cycle, an edge to a node that does not exist, a
 *       node started before its dependencies ran, an expansion that
 *       cites nothing: each one comes back as an error the model can
 *       act on, and the stored list is left alone.</li>
 * </ul>
 */
class TodoWriteToolR419lTest {

    private static Map<String, Object> sub(String id, String content, String status,
                                           String... deps) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        if (deps.length > 0) m.put("depends_on", List.of(deps));
        return m;
    }

    private static Map<String, Object> todo(String content, String status,
                                             Map<String, Object>... subs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("content", content);
        m.put("status", status);
        if (subs.length > 0) m.put("subtasks", new ArrayList<>(List.of(subs)));
        return m;
    }

    private static Tool.CallContext ctx(AppState state) {
        Tool.CallContext c = Tool.CallContext.of("sess");
        if (state != null) c.setExtra("app_state", state);
        return c;
    }

    private static Tool.ToolResult write(AppState state, Map<String, Object>... todos) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("todos", new ArrayList<>(List.of(todos)));
        return TodoWriteTool.call(input, ctx(state));
    }

    // ------------------------------------------------------------------
    // the schema
    // ------------------------------------------------------------------

    @Test
    void theSchemaOffersTheAcceptanceCriteriaAndTheDependencies() {
        Map<String, Object> schema = TodoWriteTool.build().inputSchema();
        @SuppressWarnings("unchecked")
        Map<String, Object> props =
                (Map<String, Object>) schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> items = (Map<String, Object>) props.get("todos");
        @SuppressWarnings("unchecked")
        Map<String, Object> itemSchema = (Map<String, Object>) items.get("items");
        @SuppressWarnings("unchecked")
        Map<String, Object> itemProps =
                (Map<String, Object>) itemSchema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> subs = (Map<String, Object>) itemProps.get("subtasks");
        @SuppressWarnings("unchecked")
        Map<String, Object> subSchema = (Map<String, Object>) subs.get("items");
        @SuppressWarnings("unchecked")
        Map<String, Object> subProps =
                (Map<String, Object>) subSchema.get("properties");

        assertNotNull(subProps.get("acceptance"),
                "a sub-task must be able to say how it will be judged");
        assertNotNull(subProps.get("depends_on"),
                "a sub-task must be able to say what it waits for");
        assertNotNull(itemProps.get("acceptance"),
                "a top-level todo must be able to say how it will be judged");
    }

    @Test
    void whatTheModelWritesSurvivesIntoTheStoredList() {
        AppState state = new AppState("sess", Path.of("/tmp"));
        Map<String, Object> s = sub("a", "write the code", "pending");
        s.put("acceptance", List.of("src/X.java exists", "the build passes"));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress", s, sub("b", "write the tests", "pending", "a")));

        assertFalse(r.isError(), "the plan is legal: " + r.output());
        List<Map<String, Object>> stored = state.todoList();
        assertEquals(1, stored.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> subs =
                (List<Map<String, Object>>) stored.get(0).get("subtasks");
        assertEquals(List.of("src/X.java exists", "the build passes"),
                subs.get(0).get("acceptance"));
        assertEquals(List.of("a"), subs.get(1).get("depends_on"));
    }

    @Test
    void aBareStringIsAcceptedWhereAListIsExpected() {
        // the model writes "depends_on": "a" often enough — refusing
        // that would be pedantry, not safety.
        AppState state = new AppState("sess", Path.of("/tmp"));
        Map<String, Object> b = sub("b", "write the tests", "pending");
        b.put("depends_on", "a");

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress", sub("a", "write the code", "completed"), b));

        assertFalse(r.isError(), String.valueOf(r.output()));
    }

    // ------------------------------------------------------------------
    // the rules
    // ------------------------------------------------------------------

    @Test
    void aLegalChainOfDependenciesIsAccepted() {
        AppState state = new AppState("sess", Path.of("/tmp"));
        write(state, todo("ship it", "in_progress", sub("a", "write the code", "completed")));
        int before = state.todoList().size();

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "second", "pending", "a"),
                        sub("c", "third", "pending", "b")));

        assertFalse(r.isError(), "a legal chain must not be rejected: " + r.output());
        assertEquals(before, state.todoList().size());
    }

    @Test
    void aCycleIsRejected() {
        AppState state = new AppState("sess", Path.of("/tmp"));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress",
                        sub("a", "first", "pending", "b"),
                        sub("b", "second", "pending", "a")));

        assertTrue(r.isError(), "a cycle is a deadlock, not a plan");
        assertTrue(String.valueOf(r.output()).contains("cycle"),
                "the reason must say what is wrong: " + r.output());
        assertTrue(state.todoList().isEmpty(),
                "the rejected plan must not be stored");
    }

    @Test
    void anEdgeToANodeThatDoesNotExistIsRejected() {
        AppState state = new AppState("sess", Path.of("/tmp"));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress", sub("a", "first", "pending", "ghost")));

        assertTrue(r.isError());
        assertTrue(String.valueOf(r.output()).contains("unknown sub-task"),
                "the reason must name the missing node: " + r.output());
    }

    @Test
    void aNodeThatStartsTooEarlyIsRejected() {
        AppState state = new AppState("sess", Path.of("/tmp"));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress",
                        sub("a", "first", "pending"),
                        sub("b", "second", "in_progress", "a")));

        assertTrue(r.isError(), "\"b\" started while \"a\" has not run");
        assertTrue(String.valueOf(r.output()).contains("have not run yet"),
                "the reason must say what is wrong: " + r.output());
    }

    @Test
    void anExpansionThatCitesNothingExecutedIsRejected() {
        AppState state = new AppState("sess", Path.of("/tmp"));
        write(state, todo("ship it", "in_progress", sub("a", "write the code", "completed")));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "new work", "pending", "c"),
                        sub("c", "other new work", "pending")));

        assertTrue(r.isError(),
                "a plan may only grow by citing work that has already run");
        assertTrue(String.valueOf(r.output()).contains("already-executed"),
                "the reason must say what is wrong: " + r.output());
    }

    @Test
    void aLegacyPlanWithNoDependenciesIsAccepted() {
        // ★ NOTHING BREAKS ★ every plan written before B2 has no
        // edges at all.
        AppState state = new AppState("sess", Path.of("/tmp"));

        Tool.ToolResult r = write(state,
                todo("ship it", "in_progress",
                        sub("a", "write the code", "in_progress"),
                        sub("b", "write the tests", "pending")));

        assertFalse(r.isError(), String.valueOf(r.output()));
        assertEquals(1, state.todoList().size());
    }
}
