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

import java.util.List;
import java.util.Set;

/**
 * classify a list of plan steps as either {@link #TRIVIAL}
 * (safe to auto-approve and execute) or {@link #NEEDS_APPROVAL}
 * (require user confirmation).
 *
 * <p>"Trivial" is a conservative definition: the plan must have
 * at most {@link #DEFAULT_MAX_STEPS} steps AND none of the
 * steps may involve a destructive tool. The destructive-tool
 * set is configurable via the constructor; the default includes
 * shell-execution and file-mutation tools that could lose work
 * or change system state.
 *
 * <p>The classifier takes a {@link List} of {@link Step} (a small
 * SDK-level record) instead of a UI-level plan type, so it doesn't
 * create a backwards dependency from the SDK onto the UI module.
 *
 * <p>★ R464: THIS CLASS HAS NO PRODUCTION CALLER ★ the paragraph this one
 * replaced claimed that a UI-side plan panel adapts its plan to this shape
 * — and that named a class which no longer exists: the panel belonged to the
 * OLD Java TUI (Lanterna + JLine), which the Node TUI replaced; it is not
 * in the tree, and it is not in this repository's git history either (that
 * history starts at "Initial commit: AetherCode v0.2.65"). ⇒ ⇒ the sentence
 * described a behaviour that did not exist. ⇒ ⇒ ★ AND THE TRUTH IS STRONGER
 * THAN THAT: this classifier is NOT WIRED — no production class constructs
 * it or calls {@link #classify}; the class, its two verdicts and its unit
 * tests are the whole of it — it is a capability that exists and is not
 * wired. ⇒ ⇒ the sentence above is now the whole claim, and
 * {@code scripts/check-description-truth.py} checks it from both sides: the
 * comment has to keep saying so, AND the code has to keep having no caller
 * (so the day somebody wires it, the gate goes red and the claim gets
 * corrected instead of quietly becoming false).
 */
public final class PlanClassifier {

    /** verdict. */
    public enum Verdict { TRIVIAL, NEEDS_APPROVAL }

    /** default threshold — a plan with more steps than this
     *  always needs approval. Three is small enough to keep the
     *  blast radius contained, large enough to cover common
     *  "read X, write Y, run Z" workflows. */
    public static final int DEFAULT_MAX_STEPS = 3;

    /** default destructive-tool set. Tool names are matched
     *  case-insensitively as substrings of the step title. The
     *  names follow the convention used by {@code StandardTools}
     *  in {@code aethercode-tools}. */
    public static final Set<String> DEFAULT_DESTRUCTIVE_TOOLS = Set.of(
            "bash",      // shell execution
            "shell",
            "file_write",
            "file_edit",
            "file_delete",
            "web_fetch",  // network read
            "process_kill"
    );

    /** minimal plan-step record: a title, and nothing else. It used to
     *  claim that it mirrored the shape of the old UI plan's step — but
     *  that type belonged to the old Java TUI and no longer exists (R464),
     *  so the record now states only what it IS: one step title. */
    public record Step(String title) {}

    private final int maxSteps;
    private final Set<String> destructiveTools;

    public PlanClassifier() {
        this(DEFAULT_MAX_STEPS, DEFAULT_DESTRUCTIVE_TOOLS);
    }

    public PlanClassifier(int maxSteps, Set<String> destructiveTools) {
        this.maxSteps = maxSteps;
        this.destructiveTools = destructiveTools == null
                ? Set.of()
                : Set.copyOf(destructiveTools);
    }

    /** classify a plan. Returns {@link Verdict#TRIVIAL} when
     *  the plan is safe to auto-execute, or
     *  {@link Verdict#NEEDS_APPROVAL} when the user must confirm. */
    public Verdict classify(List<Step> steps) {
        if (steps == null || steps.isEmpty()) return Verdict.NEEDS_APPROVAL;
        if (steps.size() > maxSteps) return Verdict.NEEDS_APPROVAL;
        for (var step : steps) {
            String title = step.title() == null ? "" : step.title().toLowerCase();
            for (String tool : destructiveTools) {
                if (title.contains(tool.toLowerCase())) {
                    return Verdict.NEEDS_APPROVAL;
                }
            }
        }
        return Verdict.TRIVIAL;
    }

    /** convenience for callers that just want a boolean. */
    public boolean isTrivial(List<Step> plan) {
        return classify(plan) == Verdict.TRIVIAL;
    }

    public int maxSteps() { return maxSteps; }
    public Set<String> destructiveTools() { return destructiveTools; }

    /** build a structured rationale explaining why a plan
     *  was classified one way or the other. Useful for the TUI's
     *  approval prompt. */
    public String rationale(List<Step> steps) {
        if (steps == null || steps.isEmpty()) return "no approved steps";
        if (steps.size() > maxSteps) {
            return steps.size() + " steps > max " + maxSteps;
        }
        for (var step : steps) {
            String title = step.title() == null ? "" : step.title().toLowerCase();
            for (String tool : destructiveTools) {
                if (title.contains(tool.toLowerCase())) {
                    return "step \"" + step.title() + "\" mentions destructive tool '" + tool + "'";
                }
            }
        }
        return "all " + steps.size() + " step(s) are read-only / safe";
    }
}
