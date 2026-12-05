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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R419l (B2): the todo list AS A GRAPH.
 *
 * <h2>★ WHY A GRAPH ★</h2>
 * <p>A todo list is one-dimensional — item 1, item 2, item 3. Dependencies
 * are a graph, and a graph brings questions a list does not have:
 * <ul>
 *   <li>which sub-tasks may start <b>now</b> (the ready set);</li>
 *   <li>is there a <b>cycle</b> (A waits for B, B waits for A)?</li>
 *   <li>which sub-tasks are actually independent of each other?</li>
 *   <li>if one sub-task fails, <b>who</b> is blocked by it?</li>
 * </ul>
 * <p>Before this the engine only knew the <i>order</i> of the list, so
 * "B must wait for A" was something the model wrote in prose and the
 * engine could not act on.
 *
 * <h2>★ WHAT IT HOLDS ★</h2>
 * <p>Every node carries what the paper calls the three things:
 * the <b>goal</b> ({@code content}), the <b>acceptance criteria</b>
 * ({@code acceptance}) and the <b>execution state</b> ({@code status}).
 * The dependencies ({@code depends_on}) are the edges.
 *
 * <h2>★ RULE-ONLY VALIDATION ★</h2>
 * <p>The checks here are all mechanical — ids, edges, order, statuses.
 * <b>No model call happens here.</b> That is the point: the controller
 * rejects an illegal graph instantly and for free, and the expensive
 * question ("did it actually do the work?") is left to the semantic
 * acceptor, which is a different thing with a different budget.
 *
 * <h2>★ THE ALGORITHM LIVES HERE ★</h2>
 * <p>{@link #topoOrder} and {@link #readyStepsOf} are the only
 * implementations of "topological order" and "ready set" in the
 * repository — the SDK's {@code DagPlan} delegates to them rather than
 * carrying a second copy that could drift.
 */
public final class TodoGraph {

    /** the schema key that carries a node's dependency edges. */
    public static final String DEPENDS_ON = "depends_on";
    /** the schema key that carries a node's acceptance criteria. */
    public static final String ACCEPTANCE = "acceptance";

    /** the statuses that mean "this ran" — whatever the outcome was. */
    private static final Set<String> EXECUTED =
            Set.of("completed", "failed", "skipped", "cancelled");

    /**
     * One node of the plan.
     *
     * @param id         stable identity (a sub-task's own id, or a
     *                   synthetic one for a top-level todo that has
     *                   no sub-tasks)
     * @param content    the goal
     * @param status     the execution state
     * @param acceptance the acceptance criteria — "how do we know this
     *                   is done"; may be empty (a plan written before
     *                   this feature carries none)
     * @param dependsOn  the ids this node builds on
     * @param synthetic  true when the id was invented by the engine
     *                   rather than written by the model
     */
    public record Node(String id, String content, String status,
                       List<String> acceptance, List<String> dependsOn,
                       boolean synthetic) {
        public Node {
            acceptance = acceptance == null ? List.of() : List.copyOf(acceptance);
            dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
        }

        /** has this node run, whatever the outcome? */
        public boolean executed() { return isExecuted(status); }
    }

    /**
     * One rejected rule violation.
     *
     * @param kind    a stable machine-readable tag
     * @param message the human-readable reason — it goes straight back
     *                to the model, so it has to say what to fix
     */
    public record Problem(String kind, String message) {
        @Override public String toString() { return kind + ": " + message; }
    }

    private final List<Node> nodes;
    private final Map<String, Node> byId;

    private TodoGraph(List<Node> nodes) {
        this.nodes = List.copyOf(nodes);
        Map<String, Node> map = new LinkedHashMap<>();
        for (Node n : this.nodes) map.putIfAbsent(n.id(), n);
        this.byId = map;
    }

    /**
     * Read the todo list as a graph.
     *
     * <p>A sub-task is a node with the model's own id. A top-level todo
     * <b>without</b> sub-tasks is also a node (the legacy plan shape)
     * and gets a synthetic id. A top-level todo <b>with</b> sub-tasks is
     * a group, not a node — its children are the nodes.
     */
    public static TodoGraph of(List<Map<String, Object>> todos) {
        List<Node> out = new ArrayList<>();
        if (todos == null) return new TodoGraph(out);
        int todoIdx = 0;
        for (Map<String, Object> t : todos) {
            if (t == null) continue;
            Object subs = t.get("subtasks");
            boolean hasSubs = subs instanceof List<?> l && !l.isEmpty();
            if (!hasSubs) {
                String content = str(t.get("content"));
                out.add(new Node(syntheticId(todoIdx), content, str(t.get("status")),
                        stringList(t.get(ACCEPTANCE)), List.of(), true));
            } else {
                for (Object se : (List<?>) subs) {
                    if (!(se instanceof Map<?, ?> sm)) continue;
                    String id = str(sm.get("id"));
                    if (id == null || id.isBlank()) {
                        // A sub-task without an id cannot be depended
                        // on, so it gets a synthetic one too — but it
                        // is still a node.
                        id = syntheticId(todoIdx) + "#" + out.size();
                    }
                    out.add(new Node(id, str(sm.get("content")), str(sm.get("status")),
                            stringList(sm.get(ACCEPTANCE)),
                            stringList(sm.get(DEPENDS_ON)), false));
                }
            }
            todoIdx++;
        }
        return new TodoGraph(out);
    }

    public List<Node> nodes() { return nodes; }

    public Node node(String id) { return byId.get(id); }

    /** the ids of the nodes that have run, whatever the outcome. */
    public Set<String> executedIds() {
        Set<String> out = new LinkedHashSet<>();
        for (Node n : nodes) if (n.executed()) out.add(n.id());
        return out;
    }

    /**
     * ★ THE IDS THAT SATISFY A DEPENDENCY ★
     *
     * <p>"Ran" and "succeeded" are different things, and a dependency
     * cares about the second one: if A failed, the output B was going
     * to build on does not exist, so B is NOT ready. A dependency
     * that was <b>skipped</b> or <b>cancelled</b> counts as satisfied
     * (it was resolved on purpose), a dependency that <b>failed</b>
     * does not.
     *
     * <p>★ THIS IS THE ANSWER TO "一个子任务失败，谁该被阻塞？" ★ the
     * sub-tasks that depend on the failed one are blocked, and
     * nothing else is.
     */
    public Set<String> satisfiedIds() {
        Set<String> out = new LinkedHashSet<>();
        for (Node n : nodes) {
            String s = n.status();
            if ("completed".equals(s) || "skipped".equals(s) || "cancelled".equals(s)) {
                out.add(n.id());
            }
        }
        return out;
    }

    /** the ids of the nodes that finished successfully. */
    public Set<String> completedIds() {
        Set<String> out = new LinkedHashSet<>();
        for (Node n : nodes) if ("completed".equals(n.status())) out.add(n.id());
        return out;
    }

    /**
     * THE READY SET — the nodes that may start now.
     *
     * <p>A node is ready when every node it depends on has already
     * run. The result is in topological order, so a caller that runs
     * them in order never blocks.
     */
    public List<String> readySteps() {
        return readyStepsOf(topoOrder(), dependsMap(), satisfiedIds());
    }

    /**
     * The dependencies of {@code id} that have not run yet.
     *
     * <p>This is what the controller judges the active goal against: a
     * goal whose declared foundation has not run is not achievable
     * <i>now</i>, whatever the model believes.
     */
    public List<String> unmetDependencies(String id) {
        Node n = byId.get(id);
        if (n == null) return List.of();
        Set<String> satisfied = satisfiedIds();
        List<String> out = new ArrayList<>();
        for (String dep : n.dependsOn()) {
            if (!satisfied.contains(dep)) out.add(dep);
        }
        return out;
    }

    /** the dependency edges, as a plain map. */
    public Map<String, List<String>> dependsMap() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Node n : nodes) out.put(n.id(), n.dependsOn());
        return out;
    }

    // ------------------------------------------------------------------
    // the rules
    // ------------------------------------------------------------------

    /**
     * ★ THE RULE-ONLY CHECKS ★
     *
     * <ul>
     *   <li>{@code unknown_dependency} — an edge points at a node that
     *       does not exist. The edge is a claim about something that
     *       is not there.</li>
     *   <li>{@code self_dependency} — a node waits for itself.</li>
     *   <li>{@code cycle} — the graph is not a DAG; "B waits for A"
     *       and "A waits for B" is a deadlock, not a plan.</li>
     *   <li>{@code not_ready} — a node was started while a node it
     *       depends on has not run. This is the one that turns
     *       "B 要等 A" from prose into a rule.</li>
     * </ul>
     * <p>★ AND THE ONE THAT NEEDS HISTORY ★
     * {@link #unjustifiedExpansion} — a plan may only grow by citing
     * a step that already ran. Without it, "拆分" is free: the model
     * can invent work at any time, and every invented step looks
     * exactly like a justified one.
     */
    public List<Problem> validate() {
        List<Problem> out = new ArrayList<>();
        Set<String> known = byId.keySet();
        for (Node n : nodes) {
            for (String dep : n.dependsOn()) {
                if (n.id().equals(dep)) {
                    out.add(new Problem("self_dependency",
                            "sub-task " + n.id() + " depends on itself"));
                } else if (!known.contains(dep)) {
                    out.add(new Problem("unknown_dependency",
                            "sub-task " + n.id() + " depends on unknown sub-task " + dep));
                }
            }
        }
        // the cycle check — the topological order cannot be computed
        // when the graph has one, and a plan that cannot be ordered
        // cannot be executed.
        List<String> order;
        try {
            order = topoOrder();
        } catch (IllegalStateException e) {
            out.add(new Problem("cycle", String.valueOf(e.getMessage())));
            order = List.of();
        }
        // the readiness check — only for nodes that actually declare
        // dependencies (a node with no edges is unconstrained).
        if (!order.isEmpty()) {
            Set<String> satisfied = satisfiedIds();
            for (Node n : nodes) {
                if (n.dependsOn().isEmpty()) continue;
                if (!"in_progress".equals(n.status()) && !"completed".equals(n.status())) continue;
                List<String> waiting = new ArrayList<>();
                for (String dep : n.dependsOn()) {
                    if (!satisfied.contains(dep)) waiting.add(dep);
                }
                if (!waiting.isEmpty()) {
                    out.add(new Problem("not_ready",
                            "sub-task " + n.id() + " is " + n.status()
                                    + " but its dependencies have not run yet: "
                                    + String.join(", ", waiting)));
                }
            }
        }
        return out;
    }

    /**
     * ★ A PLAN MAY ONLY GROW BY CITING A STEP THAT ALREADY RAN ★
     *
     * <p>The paper's hard rule: "任务很宽" is not a reason to
     * decompose — every expansion must cite a prior executed step, and
     * an expansion without a citation is rejected by the runtime.
     *
     * <p>★ WHY THE FIRST PLAN IS EXEMPT ★ there is nothing to cite
     * yet. The rule bites on the <i>second</i> plan onwards, which is
     * exactly when the model is adding work rather than starting it.
     *
     * @param previous the plan as it was before this write (may be
     *                 null or empty — then there is nothing to cite
     *                 and the rule does not apply)
     * @param next     the plan being written
     * @return the problems, empty when the expansion is justified
     */
    public static List<Problem> unjustifiedExpansion(List<Map<String, Object>> previous,
                                                     List<Map<String, Object>> next) {
        List<Problem> out = new ArrayList<>();
        if (previous == null || previous.isEmpty() || next == null || next.isEmpty()) {
            return out;
        }
        TodoGraph before = of(previous);
        Set<String> alreadyKnown = new LinkedHashSet<>();
        for (Node n : before.nodes()) alreadyKnown.add(n.id());
        Set<String> executedBefore = before.executedIds();
        if (executedBefore.isEmpty()) return out;   // nothing has run yet

        TodoGraph after = of(next);
        Set<String> executedNow = after.executedIds();
        // ★ THE RULE APPLIES TO PLANS THAT USE DEPENDENCIES ★ a plan
        // that declares no edges is a plain list — it never opted into
        // the decomposition mechanism, so the citation rule does not
        // touch it. (Every plan written before this feature is in
        // that category, and none of them may break.)
        boolean usesDependencies = false;
        for (TodoGraph.Node n : after.nodes()) {
            if (!n.dependsOn().isEmpty()) { usesDependencies = true; break; }
        }
        if (!usesDependencies) return out;
        for (Node n : after.nodes()) {
            if (alreadyKnown.contains(n.id())) continue;   // not an expansion
            // ★ THE CITATION IS TRANSITIVE ★ a chain of new steps
            // ("c waits for b, b waits for a") is anchored as long as
            // the chain reaches work that has already run — reading it
            // as "each new step must cite a finished step" would
            // forbid planning ahead, which is not what the rule is
            // about. What the rule forbids is an expansion that
            // hangs off nothing.
            if (!anchoredToExecuted(after, n.id(), executedNow, new LinkedHashSet<>())) {
                out.add(new Problem("unjustified_expansion",
                        "new sub-task " + n.id() + " cites no already-executed step; "
                                + "a plan may only grow by citing work that has already run"));
            }
        }
        return out;
    }

    /**
     * Is this node anchored in work that has already run?
     *
     * <p>Walks the dependency edges upwards: the node is anchored if
     * one of its dependencies has run, or if one of its dependencies
     * is itself anchored. The graph is a DAG (the rules reject cycles
     * before this runs), so the walk terminates.
     */
    private static boolean anchoredToExecuted(TodoGraph graph, String id,
                                              Set<String> executed, Set<String> seen) {
        if (!seen.add(id)) return false;
        if (executed.contains(id)) return true;
        TodoGraph.Node n = graph.node(id);
        if (n == null) return false;
        for (String dep : n.dependsOn()) {
            if (anchoredToExecuted(graph, dep, executed, seen)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // the shared algorithm
    // ------------------------------------------------------------------

    /**
     * Kahn's algorithm — the topological order of the graph.
     *
     * <p>★ ONE IMPLEMENTATION ★ the SDK's {@code DagPlan} calls this
     * instead of carrying its own copy; two copies of "topological
     * order" is two things that drift.
     *
     * @throws IllegalStateException when the graph has a cycle
     */
    public static List<String> topoOrder(List<String> ids,
                                         Map<String, List<String>> dependsOn) {
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        Map<String, List<String>> outgoing = new LinkedHashMap<>();
        for (String id : ids) {
            inDegree.putIfAbsent(id, 0);
            outgoing.putIfAbsent(id, new ArrayList<>());
        }
        for (Map.Entry<String, List<String>> e : dependsOn.entrySet()) {
            String id = e.getKey();
            if (!inDegree.containsKey(id)) continue;
            for (String dep : e.getValue()) {
                if (!inDegree.containsKey(dep)) continue;
                inDegree.merge(id, 1, Integer::sum);
                outgoing.computeIfAbsent(dep, k -> new ArrayList<>()).add(id);
            }
        }
        List<String> result = new ArrayList<>();
        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
            if (e.getValue() == 0) queue.add(e.getKey());
        }
        while (!queue.isEmpty()) {
            String id = queue.removeFirst();
            result.add(id);
            for (String next : outgoing.getOrDefault(id, List.of())) {
                if (inDegree.merge(next, -1, Integer::sum) == 0) queue.add(next);
            }
        }
        if (result.size() != inDegree.size()) {
            throw new IllegalStateException("the dependency graph has a cycle");
        }
        return List.copyOf(result);
    }

    /** the topological order of THIS graph. */
    public List<String> topoOrder() {
        return topoOrder(new ArrayList<>(byId.keySet()), dependsMap());
    }

    /**
     * The ready set of an arbitrary graph.
     *
     * @param topoOrder the topological order (from {@link #topoOrder})
     * @param dependsOn the edges
     * @param executed  the ids that have run
     */
    public static List<String> readyStepsOf(List<String> topoOrder,
                                            Map<String, List<String>> dependsOn,
                                            Set<String> executed) {
        List<String> out = new ArrayList<>();
        for (String id : topoOrder) {
            if (executed.contains(id)) continue;
            List<String> deps = dependsOn.getOrDefault(id, List.of());
            if (executed.containsAll(deps)) out.add(id);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // small helpers
    // ------------------------------------------------------------------

    /** is this status "it ran"? */
    public static boolean isExecuted(String status) {
        return status != null && EXECUTED.contains(status);
    }

    private static String syntheticId(int todoIndex) {
        return "todo:" + todoIndex;
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    /** read a list-of-strings field; a bare string counts as one entry. */
    private static List<String> stringList(Object o) {
        if (o == null) return List.of();
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object e : l) {
                if (e == null) continue;
                String s = e.toString();
                if (!s.isBlank()) out.add(s);
            }
            return out;
        }
        String s = o.toString();
        if (!s.isBlank()) out.add(s);
        return out;
    }
}
