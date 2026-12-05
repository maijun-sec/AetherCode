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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.aethercode.core.app.AppState;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * R419r (B8): the decomposition becomes a number.
 *
 * <p>★ THE POINT ★ The task-decomposition post's closing line is
 * "whether the decomposition is right, you cannot see". The events
 * were already there — {@code SubTaskStart} / {@code SubTaskEnd} — but
 * nothing COUNTED them, so the shape of a plan was invisible to
 * anything that was not watching the event stream.
 *
 * <p>★ WHAT IS COUNTED, AND WHAT IS NOT ★
 *
 * <ul>
 *   <li><b>started</b> — one per sub-task, on the FIRST sight of it. A
 *       re-worded item re-announces itself; that is the same sub-task
 *       and must not count twice.</li>
 *   <li><b>ended</b> — one per sub-task, on the transition into a
 *       terminal status (completed / failed / skipped). A sub-task
 *       that is closed twice (a cleared plan, a removed item) counts
 *       once.</li>
 * </ul>
 */
class QueryEngineSubTaskMetricsR419rTest {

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

    private void setTodos(List<Map<String, Object>> subtasks) {
        List<Map<String, Object>> todos = new ArrayList<>();
        Map<String, Object> t = new HashMap<>();
        t.put("content", "top");
        t.put("status", "in_progress");
        t.put("subtasks", subtasks);
        todos.add(t);
        state.setTodoList(todos);
    }

    private static Map<String, Object> sub(String id, String status, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        return m;
    }

    @Test
    void aSubTaskIsCountedOnceWhenItFirstAppears() {
        setTodos(List.of(sub("a", "pending", "do a"), sub("b", "pending", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(2, metrics.subTasksStarted(),
                "two sub-tasks entered the plan");
        assertEquals(0, metrics.subTasksEnded(),
                "neither has finished yet");
    }

    @Test
    void aReWordedSubTaskIsNotCountedTwice() {
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        // the model re-worded the item — same id, new text
        setTodos(List.of(sub("a", "pending", "do a, properly")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksStarted(),
                "a re-worded item is the SAME sub-task");
    }

    @Test
    void aFinishedSubTaskIsCountedAsEnded() {
        setTodos(List.of(sub("a", "pending", "do a"), sub("b", "pending", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        setTodos(List.of(sub("a", "completed", "do a"), sub("b", "pending", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(2, metrics.subTasksStarted());
        assertEquals(1, metrics.subTasksEnded(), "one sub-task finished");
    }

    @Test
    void aSubTaskThatEndsTwiceIsCountedOnce() {
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        setTodos(List.of(sub("a", "completed", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        // the same terminal status again — a re-announce, not a new end
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded(),
                "the counter counts endings, not events");
    }

    @Test
    void aClearedPlanEndsTheOpenSubTasks() {
        setTodos(List.of(sub("a", "pending", "do a"), sub("b", "in_progress", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(0, metrics.subTasksEnded());

        state.setTodoList(List.of());
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(2, metrics.subTasksEnded(),
                "a cleared plan closes the sub-tasks it left open");
    }

    @Test
    void aRemovedSubTaskEnds() {
        setTodos(List.of(sub("a", "pending", "do a"), sub("b", "pending", "do b")));
        engine.emitSubTaskTransitions(sink::add);
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        assertEquals(1, metrics.subTasksEnded(),
                "the item that vanished from the plan has ended");
    }

    @Test
    void theCountersAreOnTheSnapshot() {
        setTodos(List.of(sub("a", "pending", "do a")));
        engine.emitSubTaskTransitions(sink::add);
        var snap = metrics.snapshot();
        assertEquals(1L, snap.get("subTasksStarted"));
        assertEquals(0L, snap.get("subTasksEnded"));
        assertEquals(0L, snap.get("subAgentsSpawned"),
                "the spawn counter lives with them, at zero until a child exists");
    }
}
