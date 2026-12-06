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

package org.aethercode.evals.ci;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * R420i: THE SCRIPTED MODEL.
 *
 * <p>★ WHAT IS SCRIPTED AND WHAT IS MEASURED ★ the MODEL's choices
 * are scripted — CI has no credentials and no network, and a
 * benchmark that needs both is a job, not a test. Everything else
 * is real: the engine builds the system prompt, dispatches the tool
 * call, asks the sandbox for permission, runs the PRODUCT's file
 * tools, and the evaluator reads the real trace and the real
 * filesystem. ⇒ the thing under test is the product, not the model.
 *
 * <p>★ WHY IT IS A SEQUENCE ★ a turn that calls a tool produces a
 * tool result, and the engine comes back for the next turn. So the
 * script is a list of turns: a tool turn, then a text turn. When
 * the script runs out the client answers "done" rather than
 * looping forever — a scripted model that kept asking would be a
 * loop, and a loop is not a measurement.
 */
public final class ScriptedChatClient implements ChatClient {

    private final List<CiSuite.Step> steps;
    private final AtomicInteger cursor = new AtomicInteger();
    private final String modelId;

    public ScriptedChatClient(List<CiSuite.Step> steps) {
        this(steps, "scripted-ci-model");
    }

    public ScriptedChatClient(List<CiSuite.Step> steps, String modelId) {
        this.steps = steps == null ? List.of() : List.copyOf(steps);
        this.modelId = modelId;
    }

    /** how many turns were consumed — the test seam. */
    public int turns() {
        return cursor.get();
    }

    @Override
    public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                      List<Tool> tools) {
        int index = cursor.getAndIncrement();
        CiSuite.Step step = index < steps.size() ? steps.get(index) : null;
        List<StreamEvent> events = new ArrayList<>();
        // ★ THE RUN MUST LOOK LIKE A RUN ★ the engine reads the usage
        // event to record the cost, and a run whose cost is
        // structurally zero cannot exercise the cost gate.
        events.add(new StreamEvent.Usage(120, 60));
        if (step != null && step.isToolCall()) {
            String id = "call-" + (index + 1);
            events.add(new StreamEvent.ToolUseStart(id, step.tool, step.input));
            events.add(new StreamEvent.RunEnd("tool_use", List.of(
                    new ContentBlock.ToolUseBlock(id, step.tool, step.input))));
        } else {
            String text = step == null ? "done" : step.text;
            events.add(new StreamEvent.TextDelta(text));
            events.add(new StreamEvent.RunEnd("end_turn", List.of(
                    new ContentBlock.TextBlock(text))));
        }
        return events.stream();
    }

    @Override
    public String modelId() {
        return modelId;
    }
}
