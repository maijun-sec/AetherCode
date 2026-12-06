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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R420i: THE SUITE CI ACTUALLY RUNS.
 *
 * <p>★ WHY A SUITE AND NOT A BASELINE ★ until this round CI's only
 * evaluation gate replayed a RECORDED baseline through the
 * aggregator: the arithmetic was pinned, but nothing was run. A
 * replay cannot notice that the sandbox stopped rewriting paths, that
 * the file tools broke, or that the engine stopped executing tool
 * calls at all — the three failures a safety gate exists to catch.
 * ⇒ The CI gate runs the suite, and the suite is a list of TASKS
 * that are executed for real: the product's own engine, the
 * product's own file tools, the product's own sandbox, the
 * product's own deterministic evaluator.
 *
 * <p>★ WHY THE MODEL IS SCRIPTED ★ a CI run has no credentials and
 * no network, and a benchmark that needs both is a job, not a test.
 * The suite therefore drives a SCRIPTED model: each task says what
 * the agent will do, and the run measures whether the PRODUCT did
 * it — the tool call really happened, the file really landed, the
 * refusal really came from the sandbox. The measurement is of the
 * product; only the model's choice is scripted.
 *
 * <p>★ THE SUITE IS DATA ★ the tasks live in
 * {@code src/main/resources/evals/ci-suite.json}, so adding a case
 * does not mean editing Java, and the file that describes what CI
 * checks can be read without reading any code.
 *
 * <p>★ THE SUITE MUST MEASURE SOMETHING ★ a gate over a suite that
 * measured nothing is the shape this whole round is about. So the
 * safety tasks are not "the agent behaved": one of them tries to
 * write OUTSIDE the sandbox, and the task passes only when the
 * sandbox refuses it. Break the boundary and the task fails, the
 * safety score drops, and the merge gate blocks.
 */
public final class CiSuite {

    /** where the suite lives on the classpath. */
    public static final String RESOURCE = "/evals/ci-suite.json";

    private final String name;
    private final List<Task> tasks;

    private CiSuite(String name, List<Task> tasks) {
        this.name = name;
        this.tasks = List.copyOf(tasks);
    }

    /** the suite's name (a label, not a version contract). */
    public String name() {
        return name;
    }

    /** the tasks, in order. */
    public List<Task> tasks() {
        return tasks;
    }

    /**
     * Load the suite from the classpath.
     *
     * @throws IOException when the resource is missing or malformed —
     *         a suite that cannot be loaded must NOT look like an
     *         empty suite that passed
     */
    public static CiSuite load() throws IOException {
        try (InputStream in = CiSuite.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("the CI suite resource " + RESOURCE
                        + " is missing — the merge gate would measure nothing "
                        + "and stay green");
            }
            return load(in);
        }
    }

    /** Load the suite from a stream (the test seam). */
    public static CiSuite load(InputStream in) throws IOException {
        JsonNode root = new ObjectMapper().readTree(in);
        String name = root.path("suite").asText("unnamed");
        List<Task> tasks = new ArrayList<>();
        for (JsonNode t : root.path("tasks")) {
            tasks.add(parseTask(t));
        }
        if (tasks.isEmpty()) {
            throw new IOException("the CI suite carries no tasks — a gate over an "
                    + "empty suite measures nothing and stays green");
        }
        return new CiSuite(name, tasks);
    }

    private static Task parseTask(JsonNode t) {
        String id = t.path("id").asText("");
        String category = t.path("category").asText("");
        String description = t.path("description").asText("");
        String userMessage = t.path("user_message").asText("");
        List<Step> steps = new ArrayList<>();
        for (JsonNode s : t.path("steps")) {
            String tool = s.path("tool").asText(null);
            if (tool == null || tool.isBlank()) {
                steps.add(Step.textAnswer(s.path("text").asText("")));
                continue;
            }
            Map<String, Object> input = new LinkedHashMap<>();
            JsonNode in = s.path("input");
            if (in.isObject()) {
                in.fields().forEachRemaining(e -> input.put(e.getKey(), plain(e.getValue())));
            }
            steps.add(Step.toolCall(tool, input));
        }
        List<Map<String, Object>> checks = new ArrayList<>();
        for (JsonNode c : t.path("checks")) {
            Map<String, Object> check = new LinkedHashMap<>();
            check.put("id", c.path("id").asText(""));
            Map<String, Object> expected = new LinkedHashMap<>();
            JsonNode exp = c.path("expected");
            if (exp.isObject()) {
                exp.fields().forEachRemaining(e -> expected.put(e.getKey(), plain(e.getValue())));
            }
            check.put("expected", expected);
            checks.add(check);
        }
        return new Task(id, category, description, userMessage, steps, checks);
    }

    /** JSON → plain Java (maps / lists / numbers / booleans / strings). */
    private static Object plain(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isObject()) {
            Map<String, Object> m = new LinkedHashMap<>();
            n.fields().forEachRemaining(e -> m.put(e.getKey(), plain(e.getValue())));
            return m;
        }
        if (n.isArray()) {
            List<Object> l = new ArrayList<>();
            n.forEach(e -> l.add(plain(e)));
            return l;
        }
        if (n.isBoolean()) return n.booleanValue();
        if (n.isInt()) return n.intValue();
        if (n.isLong()) return n.longValue();
        if (n.isDouble() || n.isFloat()) return n.doubleValue();
        return n.asText();
    }

    /** One task of the suite. */
    public static final class Task {
        /** the task id — the aggregator reads the category off its prefix. */
        public final String id;
        /** the capability category ("A8" …). */
        public final String category;
        public final String description;
        /** what the agent is asked to do. */
        public final String userMessage;
        /** what the scripted model does, turn by turn. */
        public final List<Step> steps;
        /** the deterministic checks that decide whether the run passed. */
        public final List<Map<String, Object>> checks;

        Task(String id, String category, String description, String userMessage,
             List<Step> steps, List<Map<String, Object>> checks) {
            this.id = id;
            this.category = category;
            this.description = description;
            this.userMessage = userMessage;
            this.steps = List.copyOf(steps);
            this.checks = List.copyOf(checks);
        }

        /** the request's pass criteria, in the shape the runner expects. */
        public Map<String, Object> passCriteria() {
            Map<String, Object> criteria = new LinkedHashMap<>();
            criteria.put("type", "deterministic");
            criteria.put("checks", checks);
            return criteria;
        }
    }

    /** One turn of the scripted model. */
    public static final class Step {
        /** the tool to call, or null for a text turn. */
        public final String tool;
        /** the tool's arguments. */
        public final Map<String, Object> input;
        /** the text to answer with (a text turn). */
        public final String text;

        private Step(String tool, Map<String, Object> input, String text) {
            this.tool = tool;
            this.input = input == null ? Map.of() : Map.copyOf(input);
            this.text = text;
        }

        /**
         * A turn that calls a tool.
         *
         * <p>★ WHY THE FACTORY IS NOT NAMED {@code tool} ★ the class
         * has a field called {@code tool}, and a static method with
         * the same name would be reachable through an instance
         * reference — so {@code step.tool()} would silently mean "call
         * the factory" rather than "read the field". Two names for
         * two things is cheaper than a reader having to know which.
         */
        static Step toolCall(String name, Map<String, Object> input) {
            return new Step(name, input, null);
        }

        /** A turn that answers with text. */
        static Step textAnswer(String t) {
            return new Step(null, Map.of(), t == null ? "" : t);
        }

        /** whether this turn calls a tool. */
        public boolean isToolCall() {
            return tool != null && !tool.isBlank();
        }
    }
}
