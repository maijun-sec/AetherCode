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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419l (B2) — the todo list as a GRAPH.
 *
 * <h2>★ WHAT THIS PINS ★</h2>
 * <p>Before this the engine only knew the <i>order</i> of the todo
 * list, so "B must wait for A" was something the model wrote in prose
 * and the engine could not act on. These tests pin the four things
 * the graph makes possible:
 * <ul>
 *   <li>the nodes and their three attributes (goal, acceptance
 *       criteria, execution state);</li>
 *   <li>the ready set — which sub-tasks may start NOW;</li>
 *   <li>the rule-only validation — a cycle, an edge to nothing, a
 *       node started too early, an expansion that cites nothing;</li>
 *   <li>the shared algorithm — the SDK's plan and the engine's graph
 *       must not be able to disagree.</li>
 * </ul>
 */
class TodoGraphR419lTest {

    // ------------------------------------------------------------------
    // fixtures
    // ------------------------------------------------------------------

    private static Map<String, Object> sub(String id, String content, String status,
                                           String... deps) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        if (deps.length > 0) m.put("depends_on", List.of(deps));
        return m;
    }

    private static Map<String, Object> subWithCriteria(String id, String content, String status,
                                                        List<String> criteria) {
        Map<String, Object> m = sub(id, content, status);
        m.put("acceptance", criteria);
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

    private static List<Map<String, Object>> list(Map<String, Object>... todos) {
        return new ArrayList<>(List.of(todos));
    }

    private static boolean hasKind(List<TodoGraph.Problem> problems, String kind) {
        for (TodoGraph.Problem p : problems) if (p.kind().equals(kind)) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // the nodes
    // ------------------------------------------------------------------

    @Test
    void theSubTasksAreTheNodes() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "pending"))));

        assertEquals(2, g.nodes().size());
        assertEquals("write the code", g.node("a").content());
        assertEquals("write the tests", g.node("b").content());
    }

    @Test
    void aTopLevelTodoWithoutSubTasksIsOneNode() {
        // the legacy plan shape: no sub-tasks at all
        TodoGraph g = TodoGraph.of(list(todo("do the thing", "in_progress")));

        assertEquals(1, g.nodes().size());
        TodoGraph.Node n = g.nodes().get(0);
        assertTrue(n.synthetic(), "the engine invented this id — the model never wrote one");
        assertEquals("do the thing", n.content());
    }

    @Test
    void aTopLevelTodoWithSubTasksIsAGroupNotANode() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress", sub("a", "write the code", "pending"))));

        assertEquals(1, g.nodes().size());
        assertEquals("a", g.nodes().get(0).id(),
                "the group is not a node — its children are");
    }

    @Test
    void theAcceptanceCriteriaTravel() {
        // ★ THE THREE THINGS THE PAPER ASKS A NODE TO HOLD ★ the
        // goal, the acceptance criteria and the execution state.
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        subWithCriteria("a", "write the code", "pending",
                                List.of("src/X.java exists", "the build passes")))));

        TodoGraph.Node n = g.node("a");
        assertEquals("write the code", n.content());
        assertEquals(List.of("src/X.java exists", "the build passes"), n.acceptance());
        assertEquals("pending", n.status());
    }

    @Test
    void aNodeWithoutAcceptanceCriteriaIsStillANode() {
        TodoGraph g = TodoGraph.of(list(todo("do it", "in_progress", sub("a", "work", "pending"))));
        assertTrue(g.node("a").acceptance().isEmpty(),
                "a plan written before this feature carries none — that must not break anything");
    }

    // ------------------------------------------------------------------
    // the ready set
    // ------------------------------------------------------------------

    @Test
    void theReadySetIsTheNodesWhoseDependenciesRan() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "pending", "a"),
                        sub("c", "write the docs", "pending"))));

        // "a" ran, so "b" (which depends on it) is ready; "c" has no
        // dependencies, so it was ready all along.
        //
        // ★ THE ORDER IS THE TOPOLOGICAL ORDER ★ Kahn's algorithm
        // emits the zero-in-degree nodes first ("c"), and "b" only
        // joins the queue once "a" has been emitted — so "b" lands
        // after "c". WHICH steps are ready is the contract; their
        // relative order is not.
        assertEquals(List.of("c", "b"), g.readySteps());
        assertEquals(java.util.Set.of("b", "c"),
                new java.util.HashSet<>(g.readySteps()));
    }

    @Test
    void aNodeThatWaitedForSomethingUnfinishedIsNotReady() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "pending"),
                        sub("b", "write the tests", "pending", "a"))));

        assertEquals(List.of("a"), g.readySteps(),
                "\"b\" must wait for \"a\" — that is the whole point of the edge");
    }

    @Test
    void aNodeThatWaitsForAFailedStepIsBlocked() {
        // ★ "一个子任务失败，谁该被阻塞？" ★ "a" FAILED — so the
        // output "b" was going to build on does not exist, and "b" is
        // blocked even though "a" did run. "a" itself is still ready:
        // a failed step may be RETRIED.
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "failed"),
                        sub("b", "write the tests", "pending", "a"),
                        sub("c", "write the docs", "pending"))));

        assertEquals(List.of("a", "c"), g.readySteps(),
                "\"a\" may be retried, \"c\" never waited for it — but \"b\" is blocked");
        assertEquals(List.of("a"), g.unmetDependencies("b"));
    }

    @Test
    void aSkippedDependencyDoesNotBlock() {
        // a dependency that was RESOLVED on purpose (skipped) is not
        // a broken foundation
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "skipped"),
                        sub("b", "write the tests", "pending", "a"))));

        assertEquals(List.of("b"), g.readySteps());
    }

    @Test
    void theUnmetDependenciesAreNamed() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "pending"),
                        sub("b", "write the tests", "pending", "a"))));

        assertEquals(List.of("a"), g.unmetDependencies("b"));
        assertTrue(g.unmetDependencies("a").isEmpty());
    }

    @Test
    void theTopologicalOrderIsDeterministic() {
        // ★ THE ORDER MUST NOT DEPEND ON A HASH TABLE ★ the previous
        // implementation of this algorithm iterated a HashMap, so two
        // independent nodes came out in an order that was an accident
        // of the hash table. The engine's algorithm is declaration
        // order now, and the SDK's plan uses this one.
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "first", "pending"),
                        sub("b", "second", "pending"),
                        sub("c", "third", "pending"))));

        assertEquals(List.of("a", "b", "c"), g.topoOrder());
    }

    // ------------------------------------------------------------------
    // the rules
    // ------------------------------------------------------------------

    @Test
    void anEdgeToANodeThatDoesNotExistIsRejected() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the tests", "pending", "ghost"))));

        List<TodoGraph.Problem> problems = g.validate();
        assertTrue(hasKind(problems, "unknown_dependency"),
                "an edge to nothing is a claim about something that is not there: " + problems);
    }

    @Test
    void aNodeThatWaitsForItselfIsRejected() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the tests", "pending", "a"))));

        assertTrue(hasKind(g.validate(), "self_dependency"));
    }

    @Test
    void aCycleIsRejected() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "first", "pending", "b"),
                        sub("b", "second", "pending", "a"))));

        List<TodoGraph.Problem> problems = g.validate();
        assertTrue(hasKind(problems, "cycle"),
                "\"A waits for B\" and \"B waits for A\" is a deadlock, not a plan: " + problems);
    }

    @Test
    void aNodeMayNotStartBeforeItsDependenciesRan() {
        // ★ "B 要等 A" TURNS FROM PROSE INTO A RULE ★
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "pending"),
                        sub("b", "write the tests", "in_progress", "a"))));

        List<TodoGraph.Problem> problems = g.validate();
        assertTrue(hasKind(problems, "not_ready"),
                "\"b\" is running but \"a\" has not run: " + problems);
    }

    @Test
    void aNodeMayStartOnceItsDependenciesRan() {
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "in_progress", "a"))));

        assertTrue(g.validate().isEmpty(),
                "the same plan with \"a\" finished is legal: " + g.validate());
    }

    @Test
    void aLegacyPlanWithNoDependenciesIsAlwaysValid() {
        // ★ BACKWARD COMPATIBILITY IS A RULE, NOT A HOPE ★ every plan
        // written before this feature has no edges at all, and none of
        // the rules may fire on it.
        TodoGraph g = TodoGraph.of(list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "in_progress"),
                        sub("b", "write the tests", "pending"))));

        assertTrue(g.validate().isEmpty());
    }

    // ------------------------------------------------------------------
    // the citation rule
    // ------------------------------------------------------------------

    @Test
    void aPlanMayOnlyGrowByCitingAnExecutedStep() {
        // ★ THE PAPER'S HARD RULE ★ "任务很宽" is not a reason to
        // decompose: every expansion must cite a prior executed step.
        List<Map<String, Object>> previous = list(
                todo("ship it", "in_progress", sub("a", "write the code", "completed")));
        List<Map<String, Object>> next = list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "pending", "a"),
                        sub("c", "do something else", "pending", "a")));

        assertTrue(TodoGraph.unjustifiedExpansion(previous, next).isEmpty(),
                "both new sub-tasks cite \"a\", which has run");
    }

    @Test
    void anExpansionThatCitesNothingExecutedIsRejected() {
        List<Map<String, Object>> previous = list(
                todo("ship it", "in_progress", sub("a", "write the code", "completed")));
        List<Map<String, Object>> next = list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "pending", "c"),
                        sub("c", "do something else", "pending")));

        List<TodoGraph.Problem> problems = TodoGraph.unjustifiedExpansion(previous, next);
        assertTrue(hasKind(problems, "unjustified_expansion"),
                "\"b\" cites \"c\", which has not run: " + problems);
    }

    @Test
    void aChainOfNewStepsIsAnchoredInTheWorkThatHasRun() {
        // ★ THE CITATION IS TRANSITIVE ★ "c waits for b, b waits for
        // a" — the chain reaches "a", which HAS run, so the expansion
        // is justified. Reading the rule as "each new step must cite
        // a FINISHED step" would forbid planning ahead, which is not
        // what the rule is about: what it forbids is an expansion
        // that hangs off nothing.
        List<Map<String, Object>> previous = list(
                todo("ship it", "in_progress", sub("a", "write the code", "completed")));
        List<Map<String, Object>> next = list(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        sub("b", "write the tests", "pending", "a"),
                        sub("c", "write the docs", "pending", "b")));

        assertTrue(TodoGraph.unjustifiedExpansion(previous, next).isEmpty(),
                "the chain is anchored in \"a\": "
                        + TodoGraph.unjustifiedExpansion(previous, next));
    }

    @Test
    void theFirstPlanIsExemptFromTheCitationRule() {        // ★ NOTHING TO CITE, NOTHING TO REQUIRE ★ the rule bites on
        // the SECOND plan onwards, when the model is adding work
        // rather than starting it.
        List<Map<String, Object>> next = list(
                todo("ship it", "pending",
                        sub("a", "write the code", "pending"),
                        sub("b", "write the tests", "pending", "a")));

        assertTrue(TodoGraph.unjustifiedExpansion(null, next).isEmpty());
        assertTrue(TodoGraph.unjustifiedExpansion(List.of(), next).isEmpty());
    }

    @Test
    void aPlanThatOnlyRewritesItselfIsNotAnExpansion() {
        List<Map<String, Object>> previous = list(
                todo("ship it", "in_progress", sub("a", "write the code", "completed")));
        List<Map<String, Object>> next = list(
                todo("ship it", "in_progress", sub("a", "write the code", "completed")));

        assertTrue(TodoGraph.unjustifiedExpansion(previous, next).isEmpty(),
                "marking the same sub-task done is not an expansion");
    }

    @Test
    void theSharedAlgorithmIsTheOneTheSdkUses() {
        // ★ ONE IMPLEMENTATION ★ the SDK's DagPlan delegates to
        // these; two copies of "topological order" is two things that
        // drift.
        Map<String, List<String>> deps = new LinkedHashMap<>();
        deps.put("a", List.of());
        deps.put("b", List.of("a"));
        deps.put("c", List.of("b"));
        assertEquals(List.of("a", "b", "c"),
                TodoGraph.topoOrder(List.of("a", "b", "c"), deps));
        assertEquals(List.of("a"),
                TodoGraph.readyStepsOf(List.of("a", "b", "c"), deps, java.util.Set.of()));
    }
}
