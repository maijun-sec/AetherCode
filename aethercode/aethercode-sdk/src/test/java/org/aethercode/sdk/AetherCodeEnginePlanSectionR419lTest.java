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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419l (B2) — the plan's READY SET reaches the model, and the SDK's
 * {@code DagPlan} has a production consumer at last.
 *
 * <h2>★ WHY THIS TEST IS AT THE SDK LEVEL ★</h2>
 * <p>The broken half is the JOIN again: the todo list lives in the
 * engine's app state, the ready-set algorithm used to live in the
 * SDK's {@code DagPlan}, and nothing connected them. Only an
 * SDK-level test can see that the plan section reaches the system
 * prompt — and therefore that {@code DagPlan.readySteps} is now
 * called on a production path.
 */
class AetherCodeEnginePlanSectionR419lTest {

    @TempDir Path root;

    private static ChatClient capturing(AtomicReference<String> prompt) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                prompt.set(systemPrompt);
                return java.util.stream.Stream.of(
                        new StreamEvent.RunStart("r1", "m"),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m"; }
        };
    }

    private static Map<String, Object> sub(String id, String content, String status,
                                           String... deps) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("content", content);
        m.put("status", status);
        if (deps.length > 0) m.put("depends_on", List.of(deps));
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

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theReadySetReachesTheModel() throws Exception {
        AtomicReference<String> prompt = new AtomicReference<>("");
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(root)
                .tools(List.of())
                .build();
        engine.setChatClient(capturing(prompt));
        Map<String, Object> b = sub("b", "write the tests", "pending", "a");
        b.put("acceptance", List.of("the test file exists", "the suite passes"));
        engine.appState().setTodoList(new ArrayList<>(List.of(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "completed"),
                        b))));

        engine.query("keep going").toList();

        assertThat(prompt.get())
                .as("the model must be told which sub-task may start now")
                .contains("[Plan]")
                .contains("write the tests");
        // ★ THE CRITERIA TRAVEL TOO ★ a criterion the model never sees
        // is a criterion it cannot meet.
        assertThat(prompt.get())
                .contains("the test file exists")
                .contains("the suite passes");
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void aPlanWithoutDependenciesDoesNotChangeThePrompt() throws Exception {
        AtomicReference<String> prompt = new AtomicReference<>("");
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(root)
                .tools(List.of())
                .build();
        engine.setChatClient(capturing(prompt));
        engine.appState().setTodoList(new ArrayList<>(List.of(
                todo("ship it", "in_progress",
                        sub("a", "write the code", "in_progress")))));

        engine.query("keep going").toList();

        assertThat(prompt.get())
                .as("a plan that does not use the feature must not change the prompt")
                .doesNotContain("[Plan]");
    }
}
