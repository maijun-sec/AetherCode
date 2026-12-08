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

package org.aethercode.sdk;

import org.aethercode.core.engine.TodoGraph;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * a minimal plan with explicit step dependencies. Each
 * step declares which other steps it depends on; a step is
 * {@link #readySteps() ready} only when all of its dependencies
 * are completed.
 *
 * <p>Topological order is computed once at construction. If the
 * graph has a cycle, the constructor throws.
 *
 * <p>This is a flat DAG — no
 * nested groups, just steps and edges. Sufficient for the common
 * case where the model lists steps and explicitly says "step 3
 * depends on step 1".
 *
 * <p>★ R464: THE COMPARISON TARGET IS GONE ★ this paragraph used to
 * contrast this DAG with the old UI plan type — and that type belonged to
 * the old Java TUI, which the Node TUI replaced; it is neither in the tree
 * nor in this repository's git history ⇒ ⇒ the comparison pointed at a type
 * that does not exist ⇒ ⇒ the shape is now stated on its own (a flat DAG:
 * steps and edges, no nested groups). ⇒ ⇒ the same claim family is pinned
 * by {@code scripts/check-description-truth.py}.
 *
 * <h2>★ R419l (B2): THIS CLASS IS NO LONGER A DEAD ISLAND ★</h2>
 * <p>It used to have no production caller at all: the capability
 * lived here, in the SDK, while the engine — which owns the todo
 * list — could not reach it. Two things changed:
 * <ul>
 *   <li>the ALGORITHM moved into the engine
 *       ({@link TodoGraph#topoOrder} / {@link TodoGraph#readyStepsOf}),
 *       so there is exactly one implementation of "topological
 *       order" and "ready set" in the repository;</li>
 *   <li>{@link #fromTodoList} builds a plan from the live todo
 *       list, and the engine calls it — so {@link #readySteps} is
 *       now on a production path.</li>
 * </ul>
 */
public final class DagPlan {

    public record Step(String id, String title, List<String> dependsOn) {
        public Step {
            dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
        }
    }

    private final List<Step> steps;
    private final Map<String, Step> byId;
    private final List<String> topoOrder;

    public DagPlan(List<Step> steps) {
        if (steps == null) throw new IllegalArgumentException("steps must not be null");
        this.steps = List.copyOf(steps);
        Map<String, Step> map = new LinkedHashMap<>();
        for (Step s : this.steps) {
            if (map.put(s.id(), s) != null) {
                throw new IllegalArgumentException("duplicate step id: " + s.id());
            }
        }
        for (Step s : this.steps) {
            for (String dep : s.dependsOn()) {
                if (!map.containsKey(dep)) {
                    throw new IllegalArgumentException(
                            "step " + s.id() + " depends on unknown step: " + dep);
                }
            }
        }
        this.byId = Collections.unmodifiableMap(map);
        // ★ THE ENGINE'S ALGORITHM ★ Kahn's algorithm lives in
        // core now, so the SDK's plan and the engine's todo graph
        // cannot disagree about what is ready.
        this.topoOrder = TodoGraph.topoOrder(new ArrayList<>(map.keySet()), dependsMap());
    }

    public List<Step> steps() { return steps; }
    public Step get(String id) { return byId.get(id); }
    public List<String> topoOrder() { return topoOrder; }

    /** compute the set of step ids whose dependencies are
     *  all in {@code completed}. The result is in topological
     *  order so the caller can process them sequentially. */
    public List<String> readySteps(Set<String> completed) {
        if (completed == null) completed = Set.of();
        return TodoGraph.readyStepsOf(topoOrder, dependsMap(), completed);
    }

    /** is the plan fully done? */
    public boolean isComplete(Set<String> completed) {
        if (completed == null) return steps.isEmpty();
        for (Step s : steps) {
            if (!completed.contains(s.id())) return false;
        }
        return true;
    }

    /** the dependency edges of this plan. */
    public Map<String, List<String>> dependsMap() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Step s : steps) out.put(s.id(), s.dependsOn());
        return out;
    }

    /**
     * ★ BUILD A PLAN FROM THE LIVE TODO LIST ★
     *
     * <p>This is what gives the class a production caller: the
     * engine reads its own todo list through this method and asks
     * {@link #readySteps} which sub-tasks may start now.
     *
     * <p>Edges that point at a node that does not exist are dropped
     * rather than fatal: the write path already rejects such a plan,
     * so reaching this state means the list came from somewhere else
     * — and a plan view must not throw on data it did not author.
     */
    public static DagPlan fromTodoList(List<Map<String, Object>> todos) {
        return fromTodoGraph(TodoGraph.of(todos));
    }

    /** the same, from an already-parsed todo graph. */
    public static DagPlan fromTodoGraph(TodoGraph graph) {
        List<Step> steps = new ArrayList<>();
        Set<String> known = new LinkedHashSet<>();
        for (TodoGraph.Node n : graph.nodes()) known.add(n.id());
        for (TodoGraph.Node n : graph.nodes()) {
            List<String> deps = new ArrayList<>();
            for (String d : n.dependsOn()) {
                if (known.contains(d)) deps.add(d);
            }
            steps.add(new Step(n.id(), n.content(), deps));
        }
        return new DagPlan(steps);
    }

    /** validate that all dependencies form a DAG.
     *  Throws if the plan is invalid. */
    public void validate() {
        // constructor already did this; expose for clarity.
    }

    /** convenience builder. */
    public static DagPlan of(Step... steps) {
        return new DagPlan(List.of(steps));
    }

    /** returns the set of step ids in {@code completed} —
     *  useful as input to {@link #readySteps(Set)} and
     *  {@link #isComplete(Set)}. */
    public static Set<String> completedSetOf(String... ids) {
        Set<String> set = new HashSet<>();
        for (String id : ids) set.add(id);
        return set;
    }
}
