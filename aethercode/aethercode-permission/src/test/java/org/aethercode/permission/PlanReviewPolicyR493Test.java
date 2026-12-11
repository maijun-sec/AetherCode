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

package org.aethercode.permission;

import org.aethercode.core.app.AppState;
import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R493: the policy asks about a PLAN, and asks about a NEW plan only.
 *
 * <p>★ WHAT THIS PINS ★ the daemon path used to have no plan review at
 * all: a {@code todo_write} call was an ordinary tool call, so the user
 * was asked "may this tool run" about a plan they could not see, and a
 * rejection said nothing about what the model should do next.
 *
 * <p>★ THE GRANULARITY ★ the model rewrites the whole todo list on
 * every call, so the review has to be about a plan and not about a
 * call: the same items are the same plan, and the session's own list is
 * the plan the user accepted.
 */
class PlanReviewPolicyR493Test {

    /** a tool that proposes a plan, the way the daemon's todo_write does. */
    private static Tool planTool() {
        return new Tool() {
            @Override public String name() { return "todo_write"; }
            @Override public String description() { return "plan"; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public boolean isPlanProposal(Map<String, Object> input) {
                Object todos = input == null ? null : input.get("todos");
                return todos instanceof List<?> list && !list.isEmpty();
            }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<Tool.ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
            }
        };
    }

    private static Tool plainTool() {
        return new Tool() {
            @Override public String name() { return "file_write"; }
            @Override public String description() { return "write"; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<Tool.ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
            }
        };
    }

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

    /** the questions the prompter was asked. */
    private static final class Recorder implements ToolPermissionPrompter {
        final List<String> questions = new ArrayList<>();
        @Override public CompletableFuture<PermissionResult> ask(
                Tool tool, Map<String, Object> input, String question) {
            questions.add(question);
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }
    }

    private static ProjectPermissionPolicy policy(ToolPermissionPrompter prompter) {
        return new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, prompter);
    }

    @Test
    void aPlanProposal_isAskedAsAPlanReview() {
        Recorder rec = new Recorder();
        policy(rec).check(planTool(), plan("write the parser"), Tool.CallContext.of("s")).join();

        assertThat(rec.questions).hasSize(1);
        assertThat(rec.questions.get(0))
                .as("the question must be the plan's question")
                .contains("Review Plan")
                .contains("write the parser");
    }

    @Test
    void theSamePlan_isNotAskedAgain() {
        Recorder rec = new Recorder();
        ProjectPermissionPolicy p = policy(rec);

        // the session already holds this plan (the user approved it and
        // the tool ran) -- a rewrite of the same items is not a new plan.
        AppState state = new AppState("s", Path.of(""));
        state.setTodoList(List.of(Map.of("content", "write the parser", "status", "completed")));
        Tool.CallContext ctx = Tool.CallContext.of("s");
        ctx.setExtra("app_state", state);

        p.check(planTool(), plan("write the parser"), ctx).join();

        assertThat(rec.questions)
                .as("the same plan must not be reviewed again")
                .isEmpty();
    }

    @Test
    void aChangedPlan_isAskedAgain() {
        Recorder rec = new Recorder();
        ProjectPermissionPolicy p = policy(rec);

        AppState state = new AppState("s", Path.of(""));
        state.setTodoList(List.of(Map.of("content", "write the parser", "status", "pending")));
        Tool.CallContext ctx = Tool.CallContext.of("s");
        ctx.setExtra("app_state", state);

        p.check(planTool(), plan("write the parser", "add the query"), ctx).join();

        assertThat(rec.questions)
                .as("a plan with a new item is a new plan")
                .hasSize(1);
    }

    @Test
    void anOrdinaryTool_isStillAskedTheOrdinaryQuestion() {
        Recorder rec = new Recorder();
        policy(rec).check(plainTool(), Map.of("file_path", "x"), Tool.CallContext.of("s")).join();

        assertThat(rec.questions).hasSize(1);
        assertThat(rec.questions.get(0))
                .as("only a plan gets the plan's question")
                .doesNotContain("Review Plan")
                .contains("file_write");
    }

    @Test
    void theReview_isAskedOnlyOnce() {
        AtomicInteger asks = new AtomicInteger();
        ToolPermissionPrompter counting = (tool, input, question) -> {
            asks.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        policy(counting).check(planTool(), plan("a"), Tool.CallContext.of("s")).join();
        assertThat(asks.get()).isEqualTo(1);
    }
}
