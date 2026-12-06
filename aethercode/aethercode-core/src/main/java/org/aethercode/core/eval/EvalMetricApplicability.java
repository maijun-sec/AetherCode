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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.metrics.MetricsCollector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R419z: WHICH METRICS AN EVAL RUN ACTUALLY MEASURED.
 *
 * <p>★ THE PROBLEM ★ the eval sandbox (see {@link EvalSandbox}) offers
 * five file tools and nothing else — no shell, no network, and no
 * delegation. That is the right boundary. But it has a consequence
 * nobody wrote down: three counters in the run's metrics snapshot are
 * <b>structurally zero</b>, because the capability behind them was
 * never in the room.
 *
 * <ul>
 *   <li>{@code subTasksStarted} / {@code subTasksEnded} are bumped when
 *       the model's plan changes — which needs the todo tool;</li>
 *   <li>{@code subAgentsSpawned} is bumped where a sub-agent is really
 *       created — which needs the spawn tool.</li>
 * </ul>
 *
 * <p>★ WHY THAT IS A DEFECT, NOT A DETAIL ★ a zero here reads as
 * "measured zero": the run spawned no sub-agent, so the agent does not
 * delegate. The truth is "this run could not delegate, because the
 * sandbox does not offer it" — a completely different statement about
 * the agent. The first one is a claim about the product; the second is
 * a fact about the harness. Publishing the first while meaning the
 * second is the exact shape this round is about: <b>a number that
 * looks like a measurement but is not one</b>.
 *
 * <p>★ WHAT THIS DOES ★ it works out which counters the run's tool
 * pool could possibly have moved, and the runner then publishes
 * <b>only the counters that were measured</b>, together with an
 * explicit list of the ones that were not. A missing counter is
 * visibly missing; a zero is not.
 *
 * <p>★ WHY THE TOOL NAMES ARE STRINGS ★ the tools live in another
 * module ({@code aethercode-tools}) and core does not depend on it —
 * on purpose, because the sandbox's boundary has to live in core. So
 * the capability is detected BY NAME, exactly as
 * {@link EvalSandbox#DEFAULT_ALLOWED_TOOLS} already is. The names are
 * constants here rather than literals at the use site, so there is one
 * spelling to get wrong.
 */
public final class EvalMetricApplicability {

    /** the tool that carries the plan (the todo list). */
    public static final String TODO_TOOL = "todo_write";

    /** the tool that closes a single sub-task. */
    public static final String SUB_TODO_TOOL = "sub_todo_write";

    /** the tool that spawns a sub-agent. */
    public static final String SPAWN_TOOL = "spawn_agent";

    /**
     * counter name → the tools whose presence makes the counter mean
     * something.
     *
     * <p>★ WHY THIS IS THE ONLY LIST ★ the capability a counter needs
     * is a fact about the counter, not about the run. If it were
     * written at the call site, the call site would be free to
     * forget one — and a forgotten counter is a counter published as a
     * fake zero.
     */
    public static final Map<String, Set<String>> COUNTER_CAPABILITIES;

    static {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        m.put(MetricsCollector.SUB_TASKS_STARTED, Set.of(TODO_TOOL, SUB_TODO_TOOL));
        m.put(MetricsCollector.SUB_TASKS_ENDED, Set.of(TODO_TOOL, SUB_TODO_TOOL));
        m.put(MetricsCollector.SUB_AGENTS_SPAWNED, Set.of(SPAWN_TOOL));
        COUNTER_CAPABILITIES = Collections.unmodifiableMap(m);
    }

    private EvalMetricApplicability() {}

    /**
     * The counters this run could NOT have measured.
     *
     * @param availableTools the tools the run's pool actually offered
     * @return the counter names, in a stable order; empty when every
     *         counter was measurable
     */
    public static Set<String> notApplicable(Set<String> availableTools) {
        Set<String> available = availableTools == null ? Set.of() : availableTools;
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> e : COUNTER_CAPABILITIES.entrySet()) {
            boolean movable = false;
            for (String tool : e.getValue()) {
                if (available.contains(tool)) {
                    movable = true;
                    break;
                }
            }
            if (!movable) out.add(e.getKey());
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * The metrics map WITHOUT the counters the run did not measure.
     *
     * <p>★ WHY THE COUNTER IS REMOVED, NOT ZEROED ★ a zero is a
     * number, and a number in a metrics snapshot is read as a
     * measurement. Removing the key makes the absence visible to every
     * consumer, including one that knows nothing about this class.
     */
    public static Map<String, Object> publishedMetrics(Map<String, Object> snapshot,
                                                        Set<String> notApplicable) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (snapshot != null) {
            for (Map.Entry<String, Object> e : snapshot.entrySet()) {
                if (notApplicable != null && notApplicable.contains(e.getKey())) continue;
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    /**
     * Why the listed counters are missing, in one sentence.
     *
     * <p>★ WHY THE TEXT IS DERIVED ★ a hard-coded sentence would go
     * stale the moment the capability table changed. The missing
     * capability is read back out of {@link #COUNTER_CAPABILITIES}.
     */
    public static String reason(Set<String> notApplicable) {
        if (notApplicable == null || notApplicable.isEmpty()) {
            return "every counter in this run was measured";
        }
        List<String> names = new ArrayList<>(notApplicable);
        List<String> caps = new ArrayList<>();
        for (String counter : names) {
            Set<String> tools = COUNTER_CAPABILITIES.get(counter);
            if (tools == null) continue;
            for (String tool : tools) {
                if (!caps.contains(tool)) caps.add(tool);
            }
        }
        return "not measured: " + String.join(", ", names)
                + " — the capability behind " + (caps.isEmpty() ? "these counters" : caps)
                + " was not available in this run; a missing counter means "
                + "'not measured', not 'measured zero'";
    }
}
