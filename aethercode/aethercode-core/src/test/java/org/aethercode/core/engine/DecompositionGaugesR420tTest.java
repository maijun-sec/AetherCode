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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.aethercode.core.app.AppState;
import org.aethercode.core.eval.EvalMetricApplicability;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * R420t (B27): the SECOND-LEVEL decomposition gauges.
 *
 * <p>★ THE POINT ★ the task-decomposition post's closing line is that
 * the engine can count <i>how much</i> it decomposed and not <i>whether
 * the decomposition was right</i>. The first-level counters (R419r:
 * {@code subTasksStarted} / {@code subTasksEnded} /
 * {@code subAgentsSpawned}) answer the first half. This round adds the
 * three gauges the post names for the second half:
 *
 * <ul>
 *   <li>the <b>step distribution</b> of a sub-task — how long it took;</li>
 *   <li>the <b>failure rate</b> — how many did not finish;</li>
 *   <li>how often <b>one</b> sub-task had to be re-planned.</li>
 * </ul>
 *
 * <p>★ EACH GAUGE HAS EXACTLY ONE FACT SITE ★
 * <ul>
 *   <li>the OUTCOME (failed / skipped) is known where the terminal
 *       status is known — the engine's sub-task transition;</li>
 *   <li>the SHAPE (steps / re-plans) is known where the step counter
 *       and the re-plan counter live — the todo run controller, which
 *       settles a sub-task when the engine stops tracking it.</li>
 * </ul>
 *
 * <p>★ WHY THE OUTCOME AND THE SHAPE ARE DIFFERENT POPULATIONS ★ the
 * outcome is counted for every sub-task that reached a terminal status;
 * the shape is counted for every sub-task the engine WORKED on. A
 * sub-task the model abandoned (started another one without finishing
 * this one) has no terminal status but its steps were really spent —
 * so the two gauges deliberately do not have the same denominator, and
 * the names say so ({@code subTasksEnded} versus
 * {@code subTasksMeasured}).
 */
class DecompositionGaugesR420tTest {

    private AppState state;
    private QueryEngine engine;
    private MetricsCollector metrics;
    private List<StreamEvent> sink;

    @BeforeEach
    void setUp() {
        state = new AppState("sess", Path.of("/tmp"));
        metrics = new MetricsCollector();
        ChatClient stub = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                return Stream.empty();
            }
            @Override public String modelId() { return "stub"; }
        };
        org.aethercode.core.engine.PermissionPolicy allowAll =
                (tool, input, ctx) -> CompletableFuture.completedFuture(
                        new org.aethercode.core.permission.PermissionResult.Allow(Map.of()));
        org.aethercode.core.engine.StreamingToolExecutor noopExec =
                new org.aethercode.core.engine.StreamingToolExecutor(allowAll, 1) {
                    @Override
                    public java.util.stream.Stream<Event> run(
                            List<ContentBlock.ToolUseBlock> batch, AppState appState) {
                        List<Event> events = new ArrayList<>();
                        events.add(new Event.BatchEnd());
                        return events.stream();
                    }
                };
        engine = new QueryEngine(state, stub, allowAll, "", null, metrics, null, noopExec, null, null);
        sink = new ArrayList<>();
    }

    // ---------------------------------------------------------------- helpers

    private void setTodos(List<Map<String, Object>> subtasks) {
        state.setTodoList(List.of(todo("top", subtasks)));
    }

    private static Map<String, Object> todo(String content, List<Map<String, Object>> subtasks) {
        Map<String, Object> t = new HashMap<>();
        t.put("content", content);
        t.put("status", "in_progress");
        t.put("subtasks", new ArrayList<>(subtasks));
        return t;
    }

    private static Map<String, Object> sub(String id, String status, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        return m;
    }

    private static ContentBlock.ToolUseBlock tool() {
        return new ContentBlock.ToolUseBlock("id-" + System.nanoTime(), "read", Map.of());
    }

    /** the controller's own view of the plan. */
    private static AppState plan(String activeContent) {
        AppState s = new AppState("sess", Path.of("/tmp"));
        s.setTodoList(List.of(todo("top", List.of(sub("a", "in_progress", activeContent)))));
        return s;
    }

    // ------------------------------------------------- 1. the outcome gauges

    @Test
    void aFailedSubTaskIsCountedAsAFailure() {
        setTodos(List.of(sub("a", "failed", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded());
        assertEquals(1, metrics.subTaskFailures(),
                "the sub-task reached the terminal status 'failed'");
        assertEquals(0, metrics.subTasksSkipped());
    }

    @Test
    void aCompletedSubTaskIsNeitherAFailureNorASkip() {
        setTodos(List.of(sub("a", "completed", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded());
        assertEquals(0, metrics.subTaskFailures());
        assertEquals(0, metrics.subTasksSkipped());
    }

    @Test
    void aRemovedSubTaskIsCountedAsSkipped() {
        setTodos(List.of(sub("a", "pending", "do a"), sub("b", "pending", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded());
        assertEquals(1, metrics.subTasksSkipped(),
                "an item that vanished from the plan never finished");
        assertEquals(0, metrics.subTaskFailures());
    }

    @Test
    void aSubTaskThatEndsTwiceIsCountedOnce() {
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        setTodos(List.of(sub("a", "failed", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded(),
                "the counter counts endings, not events");
        assertEquals(1, metrics.subTaskFailures(),
                "and the outcome is counted with it");
    }

    @Test
    void theOutcomeGaugesAreOnTheSnapshot() {
        setTodos(List.of(sub("a", "failed", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        var snap = metrics.snapshot();
        assertEquals(1L, snap.get("subTaskFailures"));
        assertEquals(0L, snap.get("subTasksSkipped"));
        assertEquals(0L, snap.get("subTasksMeasured"));
    }

    // -------------------------------------------------- 2. the shape gauges

    @Test
    void aSettledSubTaskIsMeasuredOnce() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = plan("do a");
        // three batches on the same sub-task: the third one crosses the
        // soft threshold (2), so the engine intervenes once.
        for (int i = 0; i < 3; i++) {
            c.check(List.of(tool()), List.of("read"), 0, s);
        }
        // a different sub-task takes over — the first one is settled.
        AppState next = plan("do b");
        c.check(List.of(tool()), List.of("read"), 0, next);

        List<TodoRunController.SubTaskShape> shapes = c.drainSubTaskShapes();
        assertEquals(1, shapes.size(), "exactly one sub-task was settled");
        TodoRunController.SubTaskShape shape = shapes.get(0);
        assertEquals(3, shape.steps(), "three steps were taken on it");
        assertEquals(1, shape.replans(), "and the engine intervened once");
        assertTrue(c.drainSubTaskShapes().isEmpty(),
                "a settled sub-task is handed over exactly once");
    }

    @Test
    void theStepGaugeKeepsTheTotalAndTheMaximum() {
        MetricsCollector m = new MetricsCollector();
        m.recordSubTaskShape(4, 0);
        m.recordSubTaskShape(11, 2);
        m.recordSubTaskShape(2, 1);
        assertEquals(3, m.subTasksMeasured(), "three sub-tasks were measured");
        assertEquals(17, m.subTaskStepsTotal(), "the summed step count");
        assertEquals(11, m.subTaskStepsMax(),
                "the LONGEST sub-task — the granularity signal");
        assertEquals(3, m.subTaskReplansTotal());
        assertEquals(2, m.subTaskReplansMax(),
                "the worst single sub-task's re-plan count");
    }

    @Test
    void theReplanGaugeCountsTheEngineInterventions() {
        TodoRunController c = new TodoRunController(1, 5, 5);
        AppState s = plan("do a");
        int asks = 0;
        for (int i = 0; i < 4; i++) {
            if (c.check(List.of(tool()), List.of("read"), 0, s)
                    instanceof TodoRunController.Verdict.AskLlm) {
                asks++;
            }
        }
        AppState next = plan("do b");
        c.check(List.of(tool()), List.of("read"), 0, next);

        List<TodoRunController.SubTaskShape> shapes = c.drainSubTaskShapes();
        assertEquals(1, shapes.size());
        assertEquals(asks, shapes.get(0).replans(),
                "one re-plan counted per intervention the engine made");
        assertTrue(asks >= 1, "the fixture must actually trip the threshold");
    }

    @Test
    void anEmptiedPlanSettlesTheSubTask() {
        TodoRunController c = new TodoRunController(2, 5, 5);
        AppState s = plan("do a");
        c.check(List.of(tool()), List.of("read"), 0, s);
        c.check(List.of(tool()), List.of("read"), 0, s);
        // the plan is emptied — nothing is in progress any more
        AppState empty = new AppState("sess", Path.of("/tmp"));
        empty.setTodoList(List.of());
        c.check(List.of(tool()), List.of("read"), 0, empty);

        List<TodoRunController.SubTaskShape> shapes = c.drainSubTaskShapes();
        assertEquals(1, shapes.size(), "the sub-task was over");
        assertEquals(2, shapes.get(0).steps());
    }

    @Test
    void theShapeGaugesAreOnTheSnapshot() {
        metrics.recordSubTaskShape(6, 1);
        var snap = metrics.snapshot();
        assertEquals(1L, snap.get("subTasksMeasured"));
        assertEquals(6L, snap.get("subTaskStepsTotal"));
        assertEquals(6L, snap.get("subTaskStepsMax"));
        assertEquals(1L, snap.get("subTaskReplansTotal"));
        assertEquals(1L, snap.get("subTaskReplansMax"));
    }

    // ------------------------------------------------- 3. the eval side agrees

    @Test
    void theEvalSideSaysItCannotMeasureThemWithoutThePlanTool() {
        Set<String> withoutPlan = EvalMetricApplicability.notApplicable(Set.of());
        assertTrue(withoutPlan.contains(MetricsCollector.SUB_TASK_FAILURES),
                "a run that could not write a plan cannot measure the failure rate");
        assertTrue(withoutPlan.contains(MetricsCollector.SUB_TASK_STEPS_MAX));
        assertTrue(withoutPlan.contains(MetricsCollector.SUB_TASK_REPLANS_MAX));
        assertTrue(withoutPlan.contains(MetricsCollector.SUB_TASKS_MEASURED));

        Set<String> withPlan = EvalMetricApplicability.notApplicable(Set.of("todo_write"));
        assertTrue(!withPlan.contains(MetricsCollector.SUB_TASK_FAILURES),
                "with the plan tool the run CAN move them, so they are published");
        assertTrue(!withPlan.contains(MetricsCollector.SUB_TASK_STEPS_TOTAL));
    }

    // ------------------------------------------------------- 4. end to end

    @Test
    void theEngineRecordsTheSettledShapeInTheSnapshot() {
        AppState s = new AppState("sess", Path.of("/tmp"));
        MetricsCollector m = new MetricsCollector();
        AtomicInteger turns = new AtomicInteger();
        AtomicInteger batches = new AtomicInteger();

        ChatClient client = new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
                int n = turns.incrementAndGet();
                if (n <= 2) {
                    ContentBlock.ToolUseBlock tu =
                            new ContentBlock.ToolUseBlock("call-" + n, "tick", Map.of());
                    return Stream.of(
                            new StreamEvent.RunStart("run-" + n, "test-model"),
                            new StreamEvent.ToolUseStart(tu.id(), tu.name(), tu.input()),
                            new StreamEvent.RunEnd("tool_use", List.of(tu)));
                }
                return Stream.of(
                        new StreamEvent.RunStart("run-end", "test-model"),
                        new StreamEvent.RunEnd("end_turn", List.of()));
            }
            @Override public String modelId() { return "test-model"; }
        };

        org.aethercode.core.engine.PermissionPolicy allowAll =
                (tool, input, ctx) -> CompletableFuture.completedFuture(
                        new org.aethercode.core.permission.PermissionResult.Allow(Map.of()));
        org.aethercode.core.engine.StreamingToolExecutor exec =
                new org.aethercode.core.engine.StreamingToolExecutor(allowAll, 1) {
                    @Override
                    public java.util.stream.Stream<Event> run(
                            List<ContentBlock.ToolUseBlock> batch, AppState appState) {
                        int n = batches.incrementAndGet();
                        // the first batch opens a sub-task, the second one
                        // empties the plan — that is what settles it.
                        if (n == 1) {
                            appState.setTodoList(List.of(todo("top",
                                    List.of(sub("a", "in_progress", "do a")))));
                        } else {
                            appState.setTodoList(List.of());
                        }
                        List<Event> events = new ArrayList<>();
                        for (ContentBlock.ToolUseBlock tu : batch) {
                            events.add(new Event.Started(tu.id(), tu.name(), tu.input()));
                            appState.appendMessage(Message.toolResult(tu.id(), "ok", false));
                            events.add(new Event.Completed(tu.id(), "ok", false));
                        }
                        events.add(new Event.BatchEnd());
                        return events.stream();
                    }
                };

        QueryEngine e = new QueryEngine(s, client, allowAll, "", null, m, null, exec, null, null);
        e.query("go").forEach(ev -> {});

        var snap = m.snapshot();
        assertEquals(1L, snap.get("subTasksStarted"),
                "the sub-task entered the plan");
        assertEquals(1L, snap.get("subTasksMeasured"),
                "and it was measured once the plan emptied");
        assertEquals(1L, snap.get("subTaskStepsTotal"),
                "it took one step");
        assertEquals(1L, snap.get("subTaskStepsMax"));
        assertEquals(0L, snap.get("subTaskReplansTotal"),
                "the engine never had to re-plan it");
    }
}
