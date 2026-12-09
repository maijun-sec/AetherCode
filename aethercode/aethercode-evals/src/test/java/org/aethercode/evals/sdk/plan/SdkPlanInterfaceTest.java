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

package org.aethercode.evals.sdk.plan;

import org.aethercode.sdk.DagPlan;
import org.aethercode.sdk.DagPlan.Step;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R-sdk-2: AetherCode SDK Plan Interface conformance.
 *
 * <p>Companion to {@code PlanningCapabilityTest} (R-eval-1). The
 * capability suite proves planning works on a self-contained
 * Plan/PlanStep/PlanVerifier model; this suite proves the actual
 * SDK class that the engine builds its plan from
 * ({@code DagPlan}) behaves the way the front-end assumes it does.</p>
 *
 * <p>★ R488: the suite used to also cover {@code PlanClassifier} — the
 * SDK's "is this plan trivial enough to auto-approve?" classifier.  That
 * class was the <b>Java TUI's</b> companion and had no production caller;
 * R488 retired it, so the suite retired with it.  The product's approval
 * granularity is per tool call (the permission layer), and the plan-shaped
 * surface that is actually wired is {@code DagPlan} (built by the engine
 * from the todo graph).</p>
 */
class SdkPlanInterfaceTest {

    /* ---------------- DagPlan: construction & invariants ---------------- */

    @Test
    void dagPlanRejectsNullSteps() {
        assertThrows(IllegalArgumentException.class, () -> new DagPlan(null));
    }

    @Test
    void dagPlanRejectsDuplicateStepIds() {
        List<Step> steps = List.of(
                new Step("a", "step a", List.of()),
                new Step("a", "step a duplicate", List.of())
        );
        assertThrows(IllegalArgumentException.class, () -> new DagPlan(steps));
    }

    @Test
    void dagPlanRejectsUnknownDependency() {
        List<Step> steps = List.of(
                new Step("a", "step a", List.of("does_not_exist"))
        );
        assertThrows(IllegalArgumentException.class, () -> new DagPlan(steps));
    }

    @Test
    void dagPlanRejectsCycle() {
        // a -> b -> a is a cycle, the topo sort should fail.
        List<Step> steps = List.of(
                new Step("a", "a", List.of("b")),
                new Step("b", "b", List.of("a"))
        );
        assertThrows(IllegalStateException.class, () -> new DagPlan(steps));
    }

    /* ---------------- DagPlan: ready & complete ---------------- */

    @Test
    void dagPlanReadyStepsAreInTopoOrder() {
        // a no-deps, b depends on a, c depends on a, d depends on b + c.
        List<Step> steps = List.of(
                new Step("a", "a", List.of()),
                new Step("b", "b", List.of("a")),
                new Step("c", "c", List.of("a")),
                new Step("d", "d", List.of("b", "c"))
        );
        DagPlan plan = new DagPlan(steps);
        // Nothing completed -> only a is ready.
        assertEquals(List.of("a"), plan.readySteps(Set.of()));
        // a completed -> b and c are ready.
        assertEquals(List.of("b", "c"), plan.readySteps(Set.of("a")));
        // a + b + c completed -> d is ready.
        assertEquals(List.of("d"), plan.readySteps(Set.of("a", "b", "c")));
        // All done -> nothing ready.
        assertEquals(List.of(), plan.readySteps(Set.of("a", "b", "c", "d")));
    }

    @Test
    void dagPlanIsCompleteReturnsFalseUntilAllStepsDone() {
        List<Step> steps = List.of(
                new Step("a", "a", List.of()),
                new Step("b", "b", List.of("a"))
        );
        DagPlan plan = new DagPlan(steps);
        assertFalse(plan.isComplete(Set.of()));
        assertFalse(plan.isComplete(Set.of("a")));
        assertTrue(plan.isComplete(Set.of("a", "b")));
    }

    @Test
    void dagPlanEmptyPlanIsTriviallyComplete() {
        DagPlan plan = new DagPlan(List.of());
        assertEquals(0, plan.steps().size());
        assertTrue(plan.isComplete(Set.of()));
    }

    @Test
    void dagPlanLookupById() {
        DagPlan plan = new DagPlan(List.of(
                new Step("a", "first", List.of()),
                new Step("b", "second", List.of("a"))
        ));
        assertNotNull(plan.get("a"));
        assertEquals("first", plan.get("a").title());
        assertEquals("second", plan.get("b").title());
        assertEquals(null, plan.get("does_not_exist"));
    }

    /* ---------------- Step.record immutability ---------------- */

    @Test
    void dagPlanStepDependsOnIsCopied() {
        // The SDK should copy the dependsOn list so external mutation
        // cannot change plan semantics after construction.
        java.util.List<String> mutableDeps = new java.util.ArrayList<>();
        mutableDeps.add("a");
        Step step = new Step("b", "b", mutableDeps);
        mutableDeps.add("z"); // try to mutate after construction
        // step.dependsOn() should still be ["a"], not ["a", "z"].
        assertEquals(List.of("a"), step.dependsOn());
    }
}
