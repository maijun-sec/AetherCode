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

package org.aethercode.core.plan;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R493: what a plan IS, and what the model hears when the user says no.
 *
 * <p>★ WHY THE IDENTITY MATTERS ★ the model rewrites the whole todo
 * list on every call, so "the call" cannot be the unit of a review: the
 * user would be asked about one plan three or four times. The plan's
 * identity is its top-level items -- a status change is the same plan,
 * an added item is a different one.
 */
class PlanReviewR493Test {

    private static Map<String, Object> plan(String... contents) {
        List<Map<String, Object>> todos = new ArrayList<>();
        for (String c : contents) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("content", c);
            t.put("status", "pending");
            todos.add(t);
        }
        return Map.of("todos", todos);
    }

    @Test
    void noTodoList_isNoPlan() {
        assertThat(PlanReview.shape(Map.of())).isEmpty();
        assertThat(PlanReview.shape(Map.of("todos", List.of()))).isEmpty();
        assertThat(PlanReview.shape(null)).isEmpty();
    }

    @Test
    void theIdentity_isTheItems() {
        assertThat(PlanReview.shape(plan("write the parser", "add the query")))
                .isEqualTo("add the query\nwrite the parser");
    }

    @Test
    void theIdentity_ignoresTheOrder() {
        assertThat(PlanReview.shape(plan("a", "b"))).isEqualTo(PlanReview.shape(plan("b", "a")));
    }

    @Test
    void theIdentity_ignoresTheStatus() {
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("content", "a");
        done.put("status", "completed");
        Map<String, Object> input = Map.of("todos", List.of(done));
        assertThat(PlanReview.shape(input)).isEqualTo(PlanReview.shape(plan("a")));
    }

    @Test
    void theIdentity_changesWhenAnItemIsAdded() {
        assertThat(PlanReview.shape(plan("a", "b"))).isNotEqualTo(PlanReview.shape(plan("a")));
    }

    @Test
    void theIdentity_ignoresTheSubTasks() {
        Map<String, Object> withSub = new LinkedHashMap<>();
        withSub.put("content", "a");
        withSub.put("status", "pending");
        withSub.put("subtasks", List.of(Map.of("id", "s1", "content", "detail", "status", "pending")));
        assertThat(PlanReview.shape(Map.of("todos", List.of(withSub))))
                .as("a sub-task is a detail of an item, not a separate unit of work")
                .isEqualTo(PlanReview.shape(plan("a")));
    }

    @Test
    void theQuestion_carriesThePlan() {
        String q = PlanReview.question("todo_write", plan("write the parser"));
        assertThat(q).contains("Review Plan").contains("todo_write").contains("write the parser");
    }

    @Test
    void theQuestion_isBounded() {
        String[] many = new String[15];
        for (int i = 0; i < many.length; i++) many[i] = "step " + i;
        String q = PlanReview.question("todo_write", plan(many));
        assertThat(q).contains("step 0").contains("and 3 more");
        assertThat(q).as("the summary must not carry every item").doesNotContain("step 14");
    }

    @Test
    void theQuestion_withoutAPlan_isStillAQuestion() {
        String q = PlanReview.question("todo_write", Map.of());
        assertThat(q).contains("Review Plan").doesNotContain(";");
    }

    @Test
    void theRejection_tellsTheModelWhatToDoNext() {
        String m = PlanReview.rejectionMessage("todo_write", null);
        assertThat(m)
                .contains("The user rejected the plan")
                .contains("todo_write")
                .contains("create a new and improved plan");
    }

    @Test
    void theRejection_carriesTheUsersOwnWords() {
        String m = PlanReview.rejectionMessage("todo_write", "start with the reader");
        assertThat(m)
                .contains("The user said: start with the reader.")
                .contains("create a new and improved plan");
    }

    @Test
    void samePlan_isOnlyTrueForTheSameNonEmptyPlan() {
        assertThat(PlanReview.samePlan("a", "a")).isTrue();
        assertThat(PlanReview.samePlan("a", "b")).isFalse();
        assertThat(PlanReview.samePlan("", "")).isFalse();
        assertThat(PlanReview.samePlan(null, null)).isFalse();
    }
}
