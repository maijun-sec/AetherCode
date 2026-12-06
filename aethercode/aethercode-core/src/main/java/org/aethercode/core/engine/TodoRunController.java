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

import org.aethercode.core.app.AppState;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.stream.StreamEvent.DecisionOption;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * per-sub-task adaptive control. Replaces both the per-query
 * {@code maxTurnsPerQuery} cap and the high-risk tool counter
 * that used to live in {@code ProgressLoopDetector}.
 *
 * <p>How it works:
 * <ol>
 *   <li>Each turn that lands tool calls increments the current
 *       {@code in_progress} sub-task's step count. R85: the
 *       tracked item is the sub-task (e.g. "完成模块XX的测试" / "finish writing tests for module XX"),
 *       NOT the top-level todo, so a long plan with many
 *       sub-tasks isn't bounded by a single bucket.</li>
 *   <li>When a sub-task's step count crosses a soft threshold
 *       ({@code defaultSoftThreshold = 15}), the engine injects
 *       a synthetic user message that asks the LLM to decide:
 *       continue with the current strategy, or adjust the
 *       todo list / bump the threshold.</li>
 *   <li>After {@code defaultMaxBumpsBeforeUser = 10} such LLM
 *       decisions within a single sub-task, the engine stops
 *       the loop and surfaces a {@code StreamEvent.AwaitUserDecision}
 *       so the user can decide whether to continue or change
 *       direction.</li>
 * </ol>
 *
 * <p>The controller is per-query: it resets whenever a fresh
 * {@code query()} call lands. The bump count is also reset.
 *
 * <p>Why this design:
 * <ul>
 *   <li>Sensitive commands no longer have a separate numeric
 *       cap. The user confirmed (or always-allow) the call;
 *       we trust their decision and count it like any other
 *       step toward finishing the sub-task.</li>
 *   <li>The soft threshold is per-sub-task, not per-query or
 *       per-top-level-todo, so a 5-sub-task plan that takes
 *       100 steps total is fine as long as no single sub-task
 *       dominates.</li>
 *   <li>The LLM gets the first shot at adapting — "we've been
 *       stuck on this sub-task for 15 steps, want to revise
 *       the plan or just keep going?". The user only sees a
 *       prompt after the LLM has clearly run out of ideas
 *       (10 bumps).</li>
 * </ul>
 *
 * <p>Fallback: if the model never declared any sub-tasks, the
 * controller falls back to the old "top-level in_progress todo"
 * behaviour so legacy plans (TodoWriteTool without the
 * subtasks[] field) still get the per-todo control. The
 * threshold in that fallback is the configured initial value
 * (15, not the old 30).
 *
 * <p>This class is intentionally small and pure. It does not
 * touch the LLM, the transcript, or the side-note sink — the
 * {@link QueryEngine} consults {@link #check} after each tool
 * batch and acts on the returned {@link Verdict}.
 */
public final class TodoRunController {

    /** Default soft threshold: how many tool calls/turns a
     *  single sub-task may take before we ask the LLM to adapt.
     * lowered from 30 to 15 because a sub-task is a smaller
     *  business-concept unit ("完成模块XX的测试" / "finish writing tests for module XX" — typically 3-10
     *  steps), not the whole top-level todo. */
    public static final int DEFAULT_SOFT_THRESHOLD = 15;
    /** Default bump amount: how much the soft threshold grows
     *  each time the LLM says "continue with current strategy". */
    public static final int DEFAULT_BUMP_INCREMENT = 15;
    /** Default max LLM bumps before we escalate to the user. */
    public static final int DEFAULT_MAX_BUMPS_BEFORE_USER = 10;

    /** The engine consults this after each tool batch and acts. */
    public sealed interface Verdict {
        /** No intervention — keep going. */
        record Continue() implements Verdict {}
        /** Soft threshold hit. Engine should inject the LLM
         *  "decide what to do" message and bump the threshold.
         *  The {@code summary} is for the side note.
         *
         *  <p>R419k (B1): the verdict now also carries the
         *  {@link GoalStack.Diagnosis} — a TYPED failure plus the
         *  operation that addresses it. The prompt used to ask the
         *  model "what do you want to do?" with no diagnosis at
         *  all; recovery expressed as free text cannot be acted on
         *  and cannot be counted. */
        record AskLlm(String summary, int newSoftThreshold,
                      GoalStack.Diagnosis diagnosis) implements Verdict {
            /** the pre-R419k shape — a verdict with no diagnosis. */
            public AskLlm(String summary, int newSoftThreshold) {
                this(summary, newSoftThreshold, null);
            }
        }
        /** Max bumps reached. Engine should stop the run and
         *  surface an {@code AwaitUserDecision} event.
         *
         *  <p>R419k (B1): carries the same typed diagnosis. */
        record AwaitUser(String summary, GoalStack.Diagnosis diagnosis) implements Verdict {
            /** the pre-R419k shape — a verdict with no diagnosis. */
            public AwaitUser(String summary) {
                this(summary, null);
            }
        }
    }

    private int initialSoftThreshold;
    private int bumpIncrement;
    private int maxBumpsBeforeUser;

    /** Current soft threshold (grows on each LLM-approved bump). */
    private int softThreshold;
    /** How many bumps we've issued in this query so far. */
    private int bumpsIssued;
    /** Identifier (content text) of the in_progress todo we're
     *  tracking. {@code null} = no in_progress todo. */
    private String currentTodoKey;
    /** Step count for the current in_progress todo. Reset
     *  whenever the todo changes. */
    private int currentTodoStepCount;
    /** R420t (B27): how many recovery decisions the engine issued
     *  while THIS sub-task was the active one. ★ RESET WITH THE
     *  SUB-TASK ★ a re-plan belongs to the sub-task it re-planned —
     *  carrying it over to the next one would answer a different
     *  question. */
    private int currentSubTaskReplans;
    /** R420t (B27): the sub-tasks whose shape has been settled but
     *  not yet handed over. */
    private final List<SubTaskShape> closedShapes = new ArrayList<>();

    /**
     * R419k (B1): the bounded goal stack.
     *
     * <p>★ THE PLAN IS THE MODEL'S; THE STACK IS THE ENGINE'S ★ the
     * todo list says <i>which</i> goal is active — the model owns
     * that. What the stack adds is the <b>history</b>: how deep the
     * chain went (and the bound that refuses to let it run away) and
     * how many times the current goal has already been retried.
     * The retry count is what makes
     * {@link GoalStack.FailureType#WRONG_DECOMPOSITION} detectable:
     * "the same goal, retried again and again" is a statement about
     * state, not about prose.
     */
    private final GoalStack goalStack;

    public TodoRunController() {
        this(DEFAULT_SOFT_THRESHOLD, DEFAULT_BUMP_INCREMENT, DEFAULT_MAX_BUMPS_BEFORE_USER);
    }

    public TodoRunController(int initialSoftThreshold, int bumpIncrement, int maxBumpsBeforeUser) {
        this(initialSoftThreshold, bumpIncrement, maxBumpsBeforeUser, new GoalStack());
    }

    public TodoRunController(int initialSoftThreshold, int bumpIncrement, int maxBumpsBeforeUser,
                             GoalStack goalStack) {
        if (initialSoftThreshold < 1) throw new IllegalArgumentException("initialSoftThreshold must be >= 1");
        if (bumpIncrement < 1) throw new IllegalArgumentException("bumpIncrement must be >= 1");
        if (maxBumpsBeforeUser < 1) throw new IllegalArgumentException("maxBumpsBeforeUser must be >= 1");
        this.initialSoftThreshold = initialSoftThreshold;
        this.bumpIncrement = bumpIncrement;
        this.maxBumpsBeforeUser = maxBumpsBeforeUser;
        this.softThreshold = initialSoftThreshold;
        this.goalStack = goalStack == null ? new GoalStack() : goalStack;
    }

    /** the engine's goal stack — the bounded chain of active goals. */
    public GoalStack goalStack() {
        return goalStack;
    }

    /** Initialise for a fresh user query. Resets bumps + the
     *  per-todo step counter; the soft threshold goes back to
     *  the configured initial value.
     *
     *  <p>★ R420t (B27): THE TODO KEY IS CLEARED, NOT LEFT AS-IS ★
     *  the old javadoc said the key was "left as-is so the FIRST
     *  check() call can detect the in_progress todo that's already on
     *  the list" — the code has always cleared it, so the next
     *  {@link #check} sees a changed key and restarts the step
     *  counter. The CODE is right (the step count is per query, and a
     *  step count that carried over would trip the fresh threshold on
     *  the first batch of every follow-up turn); the JAVADOC was
     *  describing a behaviour that did not exist. ⇒ A sub-task that
     *  is still in_progress when a new query starts is therefore
     *  tracked afresh, and only its LAST segment is measured — the
     *  earlier segment belongs to a step count the engine no longer
     *  has.
     */
    public void reset() {
        this.softThreshold = initialSoftThreshold;
        this.bumpsIssued = 0;
        this.currentTodoKey = null;
        this.currentTodoStepCount = 0;
        this.currentSubTaskReplans = 0;
        this.goalStack.clear();
    }

    /** Override the configured thresholds at runtime. The next
     *  {@link #reset} picks up the new initial value. Used by
     *  {@code QueryEngine.setTodoControl(...)} to let the SDK
     *  tune the controller without rebuilding it. */
    public synchronized void configure(int newInitialSoftThreshold, int newBumpIncrement, int newMaxBumpsBeforeUser) {
        if (newInitialSoftThreshold < 1) throw new IllegalArgumentException("initialSoftThreshold must be >= 1");
        if (newBumpIncrement < 1) throw new IllegalArgumentException("bumpIncrement must be >= 1");
        if (newMaxBumpsBeforeUser < 1) throw new IllegalArgumentException("maxBumpsBeforeUser must be >= 1");
        this.initialSoftThreshold = newInitialSoftThreshold;
        this.bumpIncrement = newBumpIncrement;
        this.maxBumpsBeforeUser = newMaxBumpsBeforeUser;
        this.softThreshold = newInitialSoftThreshold;
    }

    /** Inform the controller that a new tool batch has been
     *  processed (with the given tool names and any errors).
     *  Returns the verdict the engine should act on. The
     *  {@code summary} is the caller's pre-built description
     *  of what the batch did (used in side notes / ask messages). */
    public Verdict check(List<ContentBlock.ToolUseBlock> batch,
                         List<String> toolNamesInBatch,
                         int batchErrors,
                         AppState appState) {
        // Identify the current in_progress todo — and, R419k (B1), the
        // goal it serves plus the predecessors that are not done yet.
        ActiveGoal goal = findActiveGoal(appState);
        if (goal == null) {
            // No todo list, or nothing in_progress. The TodoWrite
            // tool hasn't been called yet, or all todos are done.
            // We don't enforce a step cap when there's no todo
            // — the model hasn't committed to a plan. Just reset
            // the per-todo counter and Continue.
            // ★ R420t (B27): SETTLE THE SUB-TASK FIRST ★ the plan is
            // gone, so the sub-task we were tracking is over — and its
            // step count is the one thing nobody else can recover.
            settleTrackedSubTask();
            goalStack.clear();
            return new Verdict.Continue();
        }
        if (!goal.key().equals(currentTodoKey)) {
            // The in_progress todo changed. Reset the step
            // counter for the new todo.
            // ★ R420t (B27): SETTLE THE PREVIOUS SUB-TASK FIRST ★
            // the step counter and the re-plan counter are about to be
            // overwritten, and they are only meaningful together.
            settleTrackedSubTask();
            currentTodoKey = goal.key();
            // R419k (B1): the goal stack follows the active goal.
            goalStack.sync(goal.activeGoal(), goal.terminalGoal());
        }
        currentTodoStepCount++;

        if (currentTodoStepCount <= softThreshold) {
            return new Verdict.Continue();
        }

        // Soft threshold hit. Build a summary and either ask the
        // LLM or escalate to the user.
        String summary = buildSummary(currentTodoKey, currentTodoStepCount, softThreshold,
                toolNamesInBatch, batchErrors);
        // R419k (B1): THE TYPED DIAGNOSIS ★ two checks, a typed
        // failure, and the operation that addresses it — all
        // computed from the engine's own state instead of asking
        // the model to guess why it is stuck.
        GoalStack.Diagnosis diagnosis = diagnose(goal);
        if (bumpsIssued >= maxBumpsBeforeUser) {
            // ★ R420t (B27): THE ESCALATION IS AN INTERVENTION TOO ★
            // counting only the LLM asks would make the count smaller
            // than the number of times the engine stepped in.
            currentSubTaskReplans++;
            return new Verdict.AwaitUser(summary, diagnosis);
        }
        bumpsIssued++;
        // ★ R420t (B27): THIS IS A RE-PLAN ★ the engine asked the model
        // to re-plan the sub-task it is on. Counted on the SUB-TASK,
        // not on the query — a re-plan belongs to the sub-task it
        // re-planned, and that is exactly the number the blog asks
        // for ("how often one sub-task had to be re-planned").
        currentSubTaskReplans++;
        softThreshold += bumpIncrement;
        // ★ AN OPERATION THE ENGINE CANNOT CARRY OUT IS REPORTED ★
        // the stack may refuse a push (the bound is reached), or there
        // may be no parent to go back to. Swallowing that would make
        // the summary claim a recovery that did not happen.
        String operationNote = applyOperation(diagnosis, goal);
        if (operationNote != null) {
            summary = summary + " " + operationNote;
        }
        return new Verdict.AskLlm(summary, softThreshold, diagnosis);
    }

    /**
     * R419k (B1): run the two checks and turn their verdicts into a
     * typed failure plus an operation.
     */
    private GoalStack.Diagnosis diagnose(ActiveGoal goal) {
        GoalStack.Alignment alignment =
                GoalStack.alignment(goal.activeGoal(), goal.terminalGoal());
        GoalStack.Readiness readiness =
                GoalStack.readiness(goal.unmetPreconditions());
        return GoalStack.diagnose(alignment, readiness, goalStack.retriesOnCurrent());
    }

    /**
     * R419k (B1): apply the diagnosed operation to the goal stack.
     *
     * <p>★ THE STACK IS WHAT THE ENGINE CONTROLS ★ the model owns the
     * plan; the engine owns the stack. {@code PUSH} and {@code POP}
     * are the two the engine can carry out on its own — it knows which
     * predecessor is missing, and it knows how deep the chain got.
     *
     * @return a note when the operation could NOT be carried out, or
     *         null when it was. The note goes into the summary so the
     *         side note never claims a recovery that did not happen.
     */
    private String applyOperation(GoalStack.Diagnosis diagnosis, ActiveGoal goal) {
        if (diagnosis == null) return null;
        switch (diagnosis.operation()) {
            case RETRY -> goalStack.retry();
            case PUSH -> {
                List<String> unmet = goal.unmetPreconditions();
                String next = unmet.isEmpty() ? goal.activeGoal() : unmet.get(0);
                // The bound may refuse the push — that refusal IS the
                // signal (the decomposition is running away), so it is
                // reported rather than swallowed.
                if (!goalStack.push(next, goal.terminalGoal())) {
                    return "The goal stack is already at its bound ("
                            + goalStack.depth() + " levels) — the decomposition refused to go deeper.";
                }
            }
            case POP -> {
                if (goalStack.pop() == null) {
                    return "There is no sub-goal to drop — only the terminal goal is left.";
                }
            }
            case BACKTRACK_TO_PARENT -> {
                if (!goalStack.backtrackToParent()) {
                    return "There is no parent goal to go back to.";
                }
            }
        }
        return null;
    }

    /** Build the synthetic user message that gets injected when
     *  we ask the LLM to decide. The engine appends this to
     *  the transcript as a user-role message right before the
     *  next LLM call. The LLM is expected to respond with a
     *  {@code todo_write} call (adjusting the plan) or a plain
     *  text acknowledgement that it will continue. */
    public static String buildAskLlmPrompt(String todoKey, int stepCount, int oldThreshold,
                                            int newThreshold) {
        return buildAskLlmPrompt(todoKey, stepCount, oldThreshold, newThreshold, null);
    }

    /**
     * R419k (B1): the prompt now LEADS WITH THE DIAGNOSIS.
     *
     * <p>★ WHY THE ORDER MATTERS ★ the old prompt asked the model to
     * pick an action without saying why the engine thinks it is
     * stuck. The model had to guess the reason from the step count
     * alone — and a model that guesses wrong picks the wrong action.
     * The diagnosis is computed by the engine from its own state, so
     * it goes first.
     */
    public static String buildAskLlmPrompt(String todoKey, int stepCount, int oldThreshold,
                                            int newThreshold, GoalStack.Diagnosis diagnosis) {
        StringBuilder sb = new StringBuilder();
        sb.append("[Engine] The current in-progress todo item\n");
        sb.append("\n  > ").append(todoKey).append("\n\n");
        sb.append("has now taken ").append(stepCount).append(" tool-call / turn steps\n");
        sb.append("(previous soft threshold was ").append(oldThreshold)
          .append(", bumped to ").append(newThreshold).append(").\n\n");
        if (diagnosis != null) {
            sb.append("Diagnosis: ").append(diagnosis.type())
              .append(" — engine action: ").append(diagnosis.operation());
            if (!diagnosis.reason().isEmpty()) {
                sb.append("\n  because ").append(diagnosis.reason());
            }
            // ★ THE DIAGNOSIS MUST POINT AT ONE OF THE CHOICES ★ the
            // operation names are the ENGINE's vocabulary (it owns the
            // stack); the model's choice is one of A/B/C/D. Without
            // this bridge the model is told "recommended action: POP"
            // and then asked to pick from a menu that has no POP —
            // the very guessing the typed diagnosis was meant to
            // remove.
            Recommendation rec = recommend(diagnosis.type());
            DecisionOption opt = optionByLetter(rec.letter());
            sb.append("\n  Recommended option: (").append(rec.letter()).append(")");
            if (opt != null) {
                sb.append(" ").append(opt.label());
            }
            sb.append(" — ").append(rec.instruction());
            sb.append("\n\n");
        }
        sb.append("Decide what to do — pick ONE and act on it this turn:\n");
        // Render the same options that {@link #defaultDecisionOptions()}
        // exposes to the UI, so LLM and user see identical wording
        // (single source of truth — no drift between the two views).
        List<DecisionOption> options = defaultDecisionOptions();
        for (DecisionOption o : options) {
            sb.append("  (").append(o.letter()).append(") ").append(o.label()).append(".\n");
        }
        return sb.toString();
    }

    /**
     * The default A/B/C/D decision menu surfaced to the user when
     * the per-todo controller hits its max bumps limit. Exposed
     * as a public static constant so:
     * <ul>
     *   <li>{@link StreamEvent.AwaitUserDecision} can carry the
     *       structured list to the UI for clickable cards.</li>
     *   <li>{@link #buildAskLlmPrompt} can render the same wording
     *       in the synthetic user message — single source of truth
     *       so the LLM and the user see identical option text.</li>
     *   <li>Tests can pin the menu shape (e.g. letter must stay
     *       {@code A}/{@code B}/{@code C}/{@code D} so old
     *       transcripts remain parseable).</li>
     * </ul>
     * The letters are part of the wire contract with the LLM;
     * changing them would invalidate every prior transcript that
     * references the option. Don't rename without a versioned
     * migration.
     */
    public static List<DecisionOption> defaultDecisionOptions() {
        return List.of(
                new DecisionOption("A", "Mark complete",
                        "Mark this todo complete (or move on) if it's actually done."),
                new DecisionOption("B", "Revise plan",
                        "Revise the todo list via todo_write to break this work into smaller items."),
                new DecisionOption("C", "Acknowledge",
                        "Acknowledge in plain text that the current strategy is correct and the extra steps are needed; the engine will then continue with the bumped threshold."),
                new DecisionOption("D", "Abort",
                        "Abort the rest of the plan if the goal is unachievable.")
        );
    }

    /**
     * The option letter the diagnosis recommends, plus the one-line
     * instruction that tells the model what to DO with it.
     */
    private record Recommendation(String letter, String instruction) {}

    /**
     * ★ THE BRIDGE FROM THE TYPED FAILURE TO THE MENU ★
     *
     * <p>The diagnosis names an operation the ENGINE performs on its
     * goal stack; the model is asked to pick one of the A/B/C/D
     * options. Those are two different vocabularies, and a model told
     * "recommended action: BACKTRACK_TO_PARENT" and then shown a menu
     * with no such option has to guess — which is exactly the guess
     * the typed diagnosis exists to remove.
     *
     * <p>So each failure type maps to the option that actually
     * addresses it:
     * <ul>
     *   <li>missing precondition → <b>B</b> (revise the plan: the
     *       unfinished predecessor goes first);</li>
     *   <li>wrong sub-goal → <b>B</b> (revise the plan: this item
     *       must be replaced by one that serves the goal);</li>
     *   <li>wrong decomposition → <b>B</b> (revise the plan: split
     *       the too-coarse item into smaller ones — B's own wording);</li>
     *   <li>nothing wrong → <b>C</b> (acknowledge: the strategy is
     *       right and the extra steps are needed).</li>
     * </ul>
     * <p>★ WHAT THIS BUYS ★ the letter is not the interesting part —
     * three of them are B. The value is that it RULES OUT the wrong
     * answers: "A. Mark complete" on a drifted sub-goal (marking a
     * wrong item done) and "D. Abort" on a goal that is merely slow
     * are both real mistakes, and the diagnosis now rules them out
     * before the model is asked to choose.
     */
    private static Recommendation recommend(GoalStack.FailureType type) {
        return switch (type == null ? GoalStack.FailureType.NONE : type) {
            case MISSING_PRECONDITION -> new Recommendation("B",
                    "a predecessor of this item is not done yet — do that one first.");
            case WRONG_SUBGOAL -> new Recommendation("B",
                    "this item no longer contributes to the goal it serves — replace it with one that does.");
            case WRONG_DECOMPOSITION -> new Recommendation("B",
                    "this item is too coarse — split it into smaller items.");
            case NONE -> new Recommendation("C",
                    "the strategy is right — it is simply taking longer than expected.");
        };
    }

    /** the menu option with this letter, or null when there is none. */
    private static DecisionOption optionByLetter(String letter) {
        for (DecisionOption o : defaultDecisionOptions()) {
            if (o.letter().equals(letter)) return o;
        }
        return null;
    }

    /** Build the summary string for {@link Verdict.AskLlm#summary()}
     *  and {@link Verdict.AwaitUser#summary()}. Public so tests
     *  can exercise it. */
    public static String buildSummary(String todoKey, int stepCount, int threshold,
                                      List<String> toolNames, int errors) {
        StringBuilder sb = new StringBuilder();
        sb.append("Todo '").append(truncate(todoKey, 60)).append("' has run ")
          .append(stepCount).append(" steps (soft threshold ").append(threshold).append(").");
        if (toolNames != null && !toolNames.isEmpty()) {
            sb.append(" Last batch: ").append(String.join(", ", toolNames)).append(".");
        }
        if (errors > 0) {
            sb.append(" ").append(errors).append(" tool error(s) in last batch.");
        }
        return sb.toString();
    }

    /**
     * R419k (B1): the active goal and the context it needs to be
     * judged against.
     *
     * @param key               the tracking key ("sub:" + content for a
     *                          sub-task, the content for a top-level
     *                          todo) — the pre-R419k format, kept
     *                          because the engine renders it
     * @param activeGoal        the goal being worked on
     * @param terminalGoal      the goal it serves
     * @param unmetPreconditions predecessors of the active goal that
     *                          are not finished yet
     */
    private record ActiveGoal(String key, String activeGoal, String terminalGoal,
                              List<String> unmetPreconditions) {}

    /**
     * Find the active goal in the todo list.
     *
     * <p>A sub-task in progress is the active goal and its parent
     * todo is the terminal goal; a top-level todo in progress (the
     * legacy plan shape, no {@code subtasks[]}) is both.
     */
    private static ActiveGoal findActiveGoal(AppState appState) {
        if (appState == null) return null;
        List<Map<String, Object>> todos = appState.todoList();
        if (todos == null || todos.isEmpty()) return null;
        // prefer the active sub-task over the top-level todo.
        // The key we return includes a "sub:" prefix so the
        // step-counter reset triggers even when the sub-task id
        // collides with a top-level todo content. The QueryEngine
        // uses this for display only; the engine itself doesn't
        // care about the prefix.
        // R419l (B2): the todo list is a GRAPH now — the readiness
        // check reads the DECLARED dependencies, not the list order.
        TodoGraph graph = TodoGraph.of(todos);
        for (Map<String, Object> t : todos) {
            Object subs = t.get("subtasks");
            if (!(subs instanceof List<?> subList)) continue;
            Object parentContent = t.get("content");
            String parent = parentContent == null ? "" : parentContent.toString();
            // the active sub-task is the first one in progress
            int activeIdx = -1;
            String active = null;
            String activeId = null;
            for (int i = 0; i < subList.size(); i++) {
                Object se = subList.get(i);
                if (!(se instanceof Map<?, ?> sm)) continue;
                if (!"in_progress".equals(sm.get("status"))) continue;
                Object content = sm.get("content");
                if (content == null) continue;
                active = content.toString();
                Object id = sm.get("id");
                activeId = id == null ? null : id.toString();
                activeIdx = i;
                break;
            }
            if (active == null) continue;
            // ★ THE DECLARED DEPENDENCIES WIN ★ a sub-task that says
            // "I depend on X" is judged against X — not against
            // whatever happens to sit above it in the list. Only when
            // it declares nothing do we fall back to the positional
            // guess (the pre-R419l behaviour, kept so plans written
            // before dependencies existed are still judged).
            List<String> unmet = new ArrayList<>();
            TodoGraph.Node node = activeId == null ? null : graph.node(activeId);
            if (node != null && !node.dependsOn().isEmpty()) {
                for (String depId : graph.unmetDependencies(activeId)) {
                    TodoGraph.Node dep = graph.node(depId);
                    unmet.add(dep == null ? depId : dep.content());
                }
            } else {
                // the predecessors that are not done yet — these are the
                // missing preconditions the readiness check looks at.
                for (int i = 0; i < activeIdx; i++) {
                    Object se = subList.get(i);
                    if (!(se instanceof Map<?, ?> sm)) continue;
                    Object content = sm.get("content");
                    if (content == null) continue;
                    if (!isDone(sm.get("status"))) unmet.add(content.toString());
                }
            }
            return new ActiveGoal("sub:" + active, active, parent, unmet);
        }
        // Fallback: top-level in_progress todo. Keeps legacy
        // TodoWriteTool calls (no subtasks[]) working.
        for (Map<String, Object> t : todos) {
            Object status = t.get("status");
            Object content = t.get("content");
            if ("in_progress".equals(status) && content != null) {
                String c = content.toString();
                return new ActiveGoal(c, c, c, List.of());
            }
        }
        return null;
    }

    /** is this sub-task status a finished one? */
    private static boolean isDone(Object status) {
        if (status == null) return true;
        String s = status.toString();
        return "completed".equals(s) || "skipped".equals(s) || "cancelled".equals(s);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /**
     * R420t (B27): the shape of ONE sub-task the engine measured.
     *
     * @param key     the tracking key of the sub-task
     * @param steps   how many tool-call steps it took
     * @param replans how many recovery decisions the engine issued
     *                for it
     */
    public record SubTaskShape(String key, int steps, int replans) {}

    /**
     * R420t (B27): settle the sub-task currently being tracked.
     *
     * <p>★ WHY THE TWO NUMBERS ARE SETTLED TOGETHER ★ the step count
     * and the re-plan count live in this class, and each of them is
     * half a sentence: "this sub-task took 40 steps" says nothing
     * about whether the engine had to re-plan it three times on the
     * way. Settled together, they cannot drift apart.
     *
     * <p>★ CALLED AT MOST ONCE PER SUB-TASK ★ the tracked state is
     * cleared here, so a second settlement finds nothing to settle —
     * a sub-task can never be counted twice.
     */
    private void settleTrackedSubTask() {
        if (currentTodoKey != null) {
            closedShapes.add(new SubTaskShape(currentTodoKey, currentTodoStepCount, currentSubTaskReplans));
        }
        currentTodoKey = null;
        currentTodoStepCount = 0;
        currentSubTaskReplans = 0;
    }

    /**
     * R420t (B27): hand the settled sub-task shapes to the caller.
     *
     * <p>★ WHY A DRAIN AND NOT A CALLBACK ★ this class does not know
     * who collects metrics — the engine does. A drain keeps the
     * controller free of the metrics layer and leaves "who counted it"
     * a decision the engine makes rather than one the controller
     * assumes.
     *
     * @return the shapes settled since the last drain (never null)
     */
    public List<SubTaskShape> drainSubTaskShapes() {
        if (closedShapes.isEmpty()) return List.of();
        List<SubTaskShape> out = List.copyOf(closedShapes);
        closedShapes.clear();
        return out;
    }

    public int softThreshold() { return softThreshold; }
    public int bumpsIssued() { return bumpsIssued; }
    public String currentTodoKey() { return currentTodoKey; }
    public int currentTodoStepCount() { return currentTodoStepCount; }
    public int maxBumpsBeforeUser() { return maxBumpsBeforeUser; }
    public int initialSoftThreshold() { return initialSoftThreshold; }
    public int bumpIncrement() { return bumpIncrement; }
}
