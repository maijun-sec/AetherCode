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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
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
 * R420b: AND WHICH CAPABILITIES IT ACTUALLY COVERED.
 *
 * <p>★ THE PROBLEM ★ the eval sandbox (see {@link EvalSandbox}) offers
 * seven tools — five file tools plus {@code todo_write} and
 * {@code spawn_agent} — and no shell, no network. That is the right
 * boundary. But the allowlist is only an <b>upper bound</b>: what the
 * model really gets is the caller's candidate pool INTERSECTED with it
 * ({@link EvalSandbox#narrow}), and the pool comes from the caller.
 * So three counters in the run's metrics snapshot can still be
 * <b>structurally zero</b> — the capability behind them was never in
 * the room. R420e grew the allowlist, so the reason is no longer "the
 * sandbox has no such tool"; it is "this run's pool did not have it".
 * The decision has to be made on the pool that was actually handed to
 * the model, not on the list of names the sandbox would have allowed.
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
 * <p>★ R420b: THE COUNTER LEVEL WAS NOT ENOUGH ★ "these three
 * counters are missing" is still a statement about <b>instruments</b>.
 * The reader of a scorecard does not care which counters are absent;
 * they want to know <b>what the run never tried</b> — and the honest
 * answer is a <b>capability</b>: "this run did not cover
 * multi-agent delegation, and it did not cover plan decomposition".
 * ⇒ The counter→tool map is now DERIVED from a capability table, so
 * there is still exactly one list, and the report can speak in
 * capabilities without anyone maintaining a second one.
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
     * A capability an eval run may or may not have covered.
     *
     * @param name the machine id, used on the wire
     * @param description one line saying what the capability IS
     * @param counters the counters this capability governs
     * @param tools the tools whose presence makes the capability
     *        reachable at all
     */
    public record Capability(String name, String description, List<String> counters,
                             List<String> tools) {
        public Capability {
            counters = List.copyOf(counters);
            tools = List.copyOf(tools);
        }
    }

    /**
     * ★ THE ONE LIST ★ every capability the eval suite knows about.
     *
     * <p>★ WHY THE CAPABILITY IS THE ROOT AND NOT THE COUNTER ★ the
     * counter→tool map used to be the root, and the capability had to
     * be reconstructed from it — which is only possible while every
     * counter happens to need exactly one set of tools. The root is
     * the thing a reader cares about; the counters are an
     * implementation detail of it. So the capability comes first and
     * the counter map is derived.
     *
     * <p>★ WHY THIS LIST IS HERE AND NOT AT THE USE SITE ★ the
     * capability a counter needs is a fact about the counter, not
     * about the run. If it were written at the call site, the call
     * site would be free to forget one — and a forgotten counter is a
     * counter published as a fake zero.
     */
    public static final List<Capability> CAPABILITIES = List.of(
            new Capability("plan_decomposition",
                    "breaking a task into sub-tasks",
                    // ★ R420t (B27): THE SECOND-LEVEL GAUGES BELONG TO
                    // THIS CAPABILITY ★ they are moved by the same
                    // thing — a plan the model wrote. A counter that
                    // is not listed here is a counter the eval would
                    // publish as a measured zero when the run could
                    // not decompose anything at all, which is exactly
                    // the "looks like a measurement but is not one"
                    // defect this class exists to prevent.
                    List.of(MetricsCollector.SUB_TASKS_STARTED,
                            MetricsCollector.SUB_TASKS_ENDED,
                            MetricsCollector.SUB_TASK_FAILURES,
                            MetricsCollector.SUB_TASKS_SKIPPED,
                            MetricsCollector.SUB_TASKS_MEASURED,
                            MetricsCollector.SUB_TASK_STEPS_TOTAL,
                            MetricsCollector.SUB_TASK_STEPS_MAX,
                            MetricsCollector.SUB_TASK_REPLANS_TOTAL,
                            MetricsCollector.SUB_TASK_REPLANS_MAX),
                    List.of(TODO_TOOL, SUB_TODO_TOOL)),
            new Capability("agent_delegation",
                    "handing work to another agent",
                    List.of(MetricsCollector.SUB_AGENTS_SPAWNED),
                    List.of(SPAWN_TOOL)));

    /**
     * counter name → the tools whose presence makes the counter mean
     * something.
     *
     * <p>★ DERIVED, NOT WRITTEN ★ this used to be the hand-written
     * list; it is now inverted out of {@link #CAPABILITIES}. A second
     * hand-written copy would be free to disagree with the first — and
     * a disagreement here shows up as a counter that is published as a
     * fake zero.
     */
    public static final Map<String, Set<String>> COUNTER_CAPABILITIES;

    /** counter name → the capability that governs it. */
    public static final Map<String, String> COUNTER_CAPABILITY;

    static {
        Map<String, Set<String>> byCounter = new LinkedHashMap<>();
        Map<String, String> capabilityOf = new LinkedHashMap<>();
        for (Capability c : CAPABILITIES) {
            for (String counter : c.counters()) {
                String previous = capabilityOf.put(counter, c.name());
                if (previous != null && !previous.equals(c.name())) {
                    // ★ A COUNTER IN TWO CAPABILITIES WOULD MAKE THE
                    // DERIVATION LOSSY ★ and a lossy derivation is
                    // exactly the kind of quiet drift this table
                    // exists to prevent.
                    throw new IllegalStateException(
                            "counter " + counter + " is claimed by two capabilities ("
                                    + previous + ", " + c.name() + ") — the counter→tool "
                                    + "map is derived from the capability table, so a "
                                    + "counter may belong to exactly one");
                }
                byCounter.put(counter, Set.copyOf(c.tools()));
            }
        }
        COUNTER_CAPABILITIES = Collections.unmodifiableMap(byCounter);
        COUNTER_CAPABILITY = Collections.unmodifiableMap(capabilityOf);
    }

    private EvalMetricApplicability() {}

    /**
     * R420t (B27): the counters one capability governs.
     *
     * <p>★ WHY THIS IS HERE ★ the table is the ONE list of counters — but
     * a caller that wanted "the counters of the plan capability" had to
     * spell them out, and a spelled-out copy is a second list that goes
     * stale the moment a counter is added. (It did: the R420t gauges
     * turned six assertions red, and the assertions were the stale
     * thing, not the table.)
     *
     * @param capabilityName the capability's machine id
     * @return its counters (empty when no such capability exists)
     */
    public static Set<String> countersOf(String capabilityName) {
        for (Capability c : CAPABILITIES) {
            if (c.name().equals(capabilityName)) {
                return Collections.unmodifiableSet(new LinkedHashSet<>(c.counters()));
            }
        }
        return Set.of();
    }

    /**
     * R420t (B27): every counter the table knows about.
     *
     * <p>★ WHY A HELPER AND NOT A LITERAL ★ "no tools means no counter
     * could move" is a statement about the TABLE, so it must be measured
     * against the table — a list of names written down next to it is a
     * second copy that has to be edited by hand every time a counter is
     * added, and the hand-edited copy is what goes stale.
     */
    public static Set<String> allCounters() {
        Set<String> out = new LinkedHashSet<>();
        for (Capability c : CAPABILITIES) {
            out.addAll(c.counters());
        }
        return Collections.unmodifiableSet(out);
    }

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
     * The capabilities this run could NOT have exercised.
     *
     * <p>★ WHY THIS IS THE QUESTION THE READER ACTUALLY HAS ★ the
     * counter list answers "which instruments are missing"; this
     * answers "what did this run never try". The second one is the
     * one that changes how a scorecard is read: a suite that never
     * covered multi-agent delegation cannot say anything about it,
     * and the reader has to be told that in the report's own words.
     *
     * @param availableTools the tools the run's pool actually offered
     * @return the capability names, in a stable order
     */
    public static Set<String> notApplicableCapabilities(Set<String> availableTools) {
        Set<String> available = availableTools == null ? Set.of() : availableTools;
        Set<String> out = new LinkedHashSet<>();
        for (Capability c : CAPABILITIES) {
            if (!covered(c, available)) out.add(c.name());
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * Every known capability and whether this run covered it.
     *
     * <p>★ WHY THE COVERED ONES ARE PUBLISHED TOO ★ publishing only
     * the misses answers "what is missing", not "what did this run
     * cover" — and the second question is the one a scorecard reader
     * starts from. A map of every capability with a yes/no is one
     * field and answers both.
     */
    public static Map<String, Boolean> capabilityCoverage(Set<String> availableTools) {
        Set<String> available = availableTools == null ? Set.of() : availableTools;
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (Capability c : CAPABILITIES) {
            out.put(c.name(), covered(c, available));
        }
        return Collections.unmodifiableMap(out);
    }

    private static boolean covered(Capability c, Set<String> available) {
        for (String tool : c.tools()) {
            if (available.contains(tool)) return true;
        }
        return false;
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

    /**
     * Why the listed capabilities were not covered, in one sentence.
     *
     * <p>★ WHY THE CAPABILITY GETS ITS OWN SENTENCE ★ the counter
     * sentence names instruments; this one names <b>what the run never
     * tried</b>. Reusing the counter sentence here would leave the
     * reader to do the translation themselves — and the translation is
     * the whole point.
     */
    public static String capabilityReason(Set<String> notCovered) {
        if (notCovered == null || notCovered.isEmpty()) {
            return "every capability in this run was covered";
        }
        List<String> names = new ArrayList<>();
        List<String> tools = new ArrayList<>();
        for (Capability c : CAPABILITIES) {
            if (!notCovered.contains(c.name())) continue;
            names.add(c.name() + " (" + c.description() + ")");
            for (String tool : c.tools()) {
                if (!tools.contains(tool)) tools.add(tool);
            }
        }
        return "not covered: " + String.join(", ", names)
                + " — this run offered none of " + (tools.isEmpty() ? "the tools they need" : tools)
                + "; a capability that was not covered was never measured, not measured as zero";
    }
}
