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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R419k (B1): a BOUNDED goal stack with TYPED failure attribution.
 *
 * <h2>★ WHAT THIS REPLACES ★</h2>
 * <p>Before this, when the model got stuck on a sub-task, the engine's
 * only recovery was a synthetic <b>user message</b> asking the model
 * what to do — recovery expressed as <b>free text</b>. The model could
 * answer "continue", "mark it done", or something the engine could not
 * act on, and the engine had no way to say <i>why</i> it was stuck.
 *
 * <p>This class is the explicit control state that replaces it: a
 * bounded stack of goals (terminal goal → active sub-goal → …), two
 * checks at every verification point, a <b>typed</b> failure, and one
 * of four <b>named operations</b> to apply.
 *
 * <h2>★ THE TWO CHECKS ★</h2>
 * <ul>
 *   <li><b>alignment</b> — does the active goal still contribute to
 *       the terminal goal? A goal that shares no vocabulary with the
 *       goal it serves is a goal that drifted.</li>
 *   <li><b>readiness</b> — is it achievable <i>now</i>? A goal whose
 *       predecessors are unfinished is not achievable yet, whatever
 *       the model believes.</li>
 * </ul>
 *
 * <h2>★ THE TYPED FAILURE ★</h2>
 * <p>Three failure types, each with the operation that addresses it:
 * <ul>
 *   <li>{@link FailureType#WRONG_SUBGOAL} → {@link Operation#BACKTRACK_TO_PARENT}
 *       — the active goal drifted from the goal it serves; go up.</li>
 *   <li>{@link FailureType#MISSING_PRECONDITION} → {@link Operation#PUSH}
 *       — a predecessor is unfinished; do that one next.</li>
 *   <li>{@link FailureType#WRONG_DECOMPOSITION} → {@link Operation#POP}
 *       — the goal is right but keeps failing; it is too coarse, so drop the layer and let the parent re-plan it.</li>
 * </ul>
 * <p>{@link FailureType#NONE} is not one of the three: it is the
 * "nothing is wrong, it is simply slow" case, which still needs an
 * operation ({@link Operation#RETRY}). Without it the retry path
 * would have no type to carry.
 *
 * <p>★ EACH OF THE FOUR OPERATIONS IS PRODUCED BY EXACTLY ONE TYPE ★
 * the paper names four operations ({@code PUSH} / {@code POP} /
 * {@code retry} / {@code backtrack to parent}) and the mapping is
 * one-to-one. An earlier draft mapped BOTH "missing precondition" and
 * "wrong decomposition" to {@code PUSH} — which left {@code POP}
 * unreachable, i.e. a documented operation the engine could never
 * actually be told to do. The one-to-one mapping is what makes all
 * four of them real.
 *
 * <p>★ AND A GOAL THAT IS ALIGNED BUT KEEPS FAILING IS TOO COARSE ★
 * the decomposition layer is the thing that is wrong, so the layer
 * comes off ({@code POP}) and the parent re-plans it — not a deeper
 * push, which would only bury the same too-coarse goal one level
 * down.
 *
 * <h2>★ WHY IT IS BOUNDED ★</h2>
 * <p>The stack refuses to grow past {@link #maxDepth}. A model that
 * keeps nesting sub-tasks deeper and deeper is a model whose
 * decomposition is running away — and an unbounded stack is how that
 * shows up as memory growth instead of as a refusal.
 */
public final class GoalStack {

    /** Default bound: terminal goal + three levels of sub-goal. */
    public static final int DEFAULT_MAX_DEPTH = 4;

    /**
     * WHY the active goal is stuck.
     *
     * <p>{@link #NONE} is the "not stuck, just slow" case — it is not
     * one of the paper's three failure types, but the retry path still
     * needs a type to carry.
     */
    public enum FailureType {
        /** nothing is wrong — the goal is simply taking a long time. */
        NONE,
        /** a predecessor of the active goal is unfinished. */
        MISSING_PRECONDITION,
        /** the active goal does not contribute to the goal it serves. */
        WRONG_SUBGOAL,
        /** the goal is aligned and ready but keeps failing: too coarse. */
        WRONG_DECOMPOSITION
    }

    /** WHAT to do about it. */
    public enum Operation {
        /** add a goal to the stack and work on it next. */
        PUSH,
        /** drop the current goal and fall back to its parent. */
        POP,
        /** stay on the current goal and give it more room. */
        RETRY,
        /** go back to the parent goal and re-plan from there. */
        BACKTRACK_TO_PARENT
    }

    /**
     * The diagnosis: a typed failure plus the operation that addresses
     * it, with the reason in words (the reason is what the model and
     * the user read — a typed failure alone is not actionable).
     */
    public record Diagnosis(FailureType type, Operation operation, String reason) {
        public Diagnosis {
            if (type == null) type = FailureType.NONE;
            if (operation == null) operation = Operation.RETRY;
            if (reason == null) reason = "";
        }

        /** the one-line form the side notes and the prompt use. */
        public String describe() {
            return type + " / " + operation
                    + (reason.isEmpty() ? "" : " (" + reason + ")");
        }
    }

    /** the alignment check's verdict. */
    public record Alignment(boolean aligned, String reason) {
        public Alignment {
            if (reason == null) reason = "";
        }
    }

    /** the readiness check's verdict. */
    public record Readiness(boolean ready, String reason) {
        public Readiness {
            if (reason == null) reason = "";
        }
    }

    /** One goal on the stack. */
    public static final class Frame {
        private final String goal;
        private final String parentGoal;
        private int retries;

        Frame(String goal, String parentGoal) {
            this.goal = goal == null ? "" : goal;
            this.parentGoal = parentGoal == null ? "" : parentGoal;
        }

        public String goal() { return goal; }
        public String parentGoal() { return parentGoal; }
        /** how many times this goal has been retried on this stack. */
        public int retries() { return retries; }
        void bumpRetries() { retries++; }

        @Override public String toString() {
            return goal + (parentGoal.isEmpty() ? "" : " (under: " + parentGoal + ")");
        }
    }

    private final int maxDepth;
    /** bottom = terminal goal, top = the active goal. */
    private final Deque<Frame> frames = new ArrayDeque<>();

    public GoalStack() {
        this(DEFAULT_MAX_DEPTH);
    }

    public GoalStack(int maxDepth) {
        if (maxDepth < 1) throw new IllegalArgumentException("maxDepth must be >= 1");
        this.maxDepth = maxDepth;
    }

    public int maxDepth() { return maxDepth; }

    /**
     * Make the stack describe the given chain: {@code parentGoal} (the
     * terminal goal) at the bottom, {@code goal} (the active sub-goal)
     * on top.
     *
     * <p>★ THE TODO LIST IS THE SOURCE OF TRUTH FOR <i>WHICH</i> GOAL
     * IS ACTIVE ★ the model owns the plan; the stack mirrors it. What
     * the stack adds is the <i>history</i> — how deep the chain went
     * and how often the current goal was retried.
     *
     * @return false when the chain does not fit inside the bound (the
     *         stack is then left as it was)
     */
    public boolean sync(String goal, String parentGoal) {
        String g = goal == null ? "" : goal;
        String p = parentGoal == null ? "" : parentGoal;
        int wanted = (p.isEmpty() || p.equals(g)) ? 1 : 2;
        if (wanted > maxDepth) return false;
        frames.clear();
        if (!p.isEmpty() && !p.equals(g)) frames.addLast(new Frame(p, ""));
        frames.addLast(new Frame(g, p));
        return true;
    }

    /**
     * Push a goal onto the stack.
     *
     * @return false when the stack is already at its bound — the
     *         refusal is the point: an unbounded goal stack is how a
     *         runaway decomposition hides
     */
    public boolean push(String goal, String parentGoal) {
        if (frames.size() >= maxDepth) return false;
        String parent = parentGoal != null ? parentGoal
                : (frames.isEmpty() ? "" : frames.peekLast().goal());
        frames.addLast(new Frame(goal, parent));
        return true;
    }

    /** drop the active goal. Returns it, or null when the stack was empty. */
    public Frame pop() {
        if (frames.isEmpty()) return null;
        // the terminal goal is never popped away — it is the goal the
        // whole stack serves.
        if (frames.size() == 1) return null;
        return frames.removeLast();
    }

    /**
     * Move the active goal back to its parent.
     *
     * <p>★ BACKTRACK RESETS THE PARENT'S RETRY COUNT ★ a backtrack
     * is a fresh look at the parent, not a continuation of the stuck
     * state — carrying the parent's old retry count forward would
     * make the very next diagnosis say "too coarse" for a goal that
     * has not even been tried yet.
     *
     * @return false when there is no parent to go back to
     */
    public boolean backtrackToParent() {
        if (frames.size() < 2) return false;
        frames.removeLast();
        Frame parent = frames.peekLast();
        if (parent != null) parent.retries = 0;
        return true;
    }

    /** the active goal, or null when the stack is empty. */
    public Frame current() {
        return frames.isEmpty() ? null : frames.peekLast();
    }

    /** the goal the whole stack serves, or null when the stack is empty. */
    public Frame terminal() {
        return frames.isEmpty() ? null : frames.peekFirst();
    }

    public int depth() { return frames.size(); }
    public boolean isEmpty() { return frames.isEmpty(); }

    /** how many times the active goal has been retried. */
    public int retriesOnCurrent() {
        Frame f = current();
        return f == null ? 0 : f.retries();
    }

    /** record that the active goal is being given another go. */
    public void retry() {
        Frame f = current();
        if (f != null) f.bumpRetries();
    }

    /** the stack, bottom first. */
    public List<Frame> frames() {
        return new ArrayList<>(frames);
    }

    public void clear() { frames.clear(); }

    // ------------------------------------------------------------------
    // the two checks
    // ------------------------------------------------------------------

    /**
     * ALIGNMENT: does the active goal still contribute to the terminal
     * goal?
     *
     * <p>Deterministic and lexical: the two texts must share at least
     * one term. A sub-goal that shares nothing with the goal it serves
     * has drifted — and a model that drifts is exactly the case the
     * backtrack operation exists for.
     *
     * <p>★ THE TOKENISER HANDLES CHINESE ★ a Han run is cut into
     * bigrams and a Latin run into words of three characters or more;
     * splitting on {@code \W} alone would produce NO tokens for a
     * Chinese goal, and the check would then always pass — a gate that
     * cannot fail is not a gate.
     */
    public static Alignment alignment(String activeGoal, String terminalGoal) {
        String a = activeGoal == null ? "" : activeGoal;
        String t = terminalGoal == null ? "" : terminalGoal;
        if (a.isBlank() || t.isBlank()) {
            return new Alignment(true, "no goal text to compare");
        }
        if (a.equals(t)) {
            return new Alignment(true, "the active goal IS the terminal goal");
        }
        List<String> at = contentTerms(terms(a));
        List<String> tt = contentTerms(terms(t));
        if (at.isEmpty() || tt.isEmpty()) {
            return new Alignment(true, "not enough vocabulary to judge");
        }
        for (String term : at) {
            if (tt.contains(term)) {
                return new Alignment(true, "shares \"" + term + "\" with the goal it serves");
            }
        }
        return new Alignment(false,
                "\"" + truncate(a, 40) + "\" shares no term with \""
                        + truncate(t, 40) + "\"");
    }

    /**
     * ★ STOPWORDS ARE NOT SHARED VOCABULARY ★
     *
     * <p>Without this filter every pair of English goals shares "the"
     * and the alignment check can never fail — a gate that cannot fail
     * is not a gate, and it would make the whole typed diagnosis
     * unreachable (every goal would look aligned).
     *
     * <p>The list is deliberately small and English-only: the Han
     * bigrams that would play the same role ("的测" and friends) are
     * not filtered, because a Chinese goal's bigrams carry most of
     * its meaning and filtering them would throw away the signal.
     */
    private static final java.util.Set<String> STOPWORDS = java.util.Set.of(
            "the", "and", "for", "with", "that", "this", "from", "into", "onto",
            "over", "under", "are", "was", "were", "has", "have", "had", "not",
            "but", "you", "your", "our", "its", "their", "them", "they", "all",
            "any", "can", "will", "would", "should", "could", "may", "might",
            "must", "shall", "per", "via", "out", "off", "new", "old", "get",
            "set", "add", "run", "use", "let", "now", "then", "than", "too",
            "just", "only", "also", "some", "such", "own", "same", "both",
            "each", "few", "other", "more", "most", "does", "done", "here",
            "when", "what", "which", "while", "where", "who", "why", "how",
            "about", "after", "before", "through", "without", "within",
            "between", "during", "still", "yet", "ever", "never", "always",
            "often", "already", "almost", "enough", "quite", "rather", "very",
            "been", "being", "having", "there", "these", "those", "her", "his",
            "she", "him");

    /** the terms that carry meaning (the stopwords are dropped). */
    private static List<String> contentTerms(List<String> terms) {
        List<String> out = new ArrayList<>();
        for (String t : terms) {
            if (STOPWORDS.contains(t)) continue;
            out.add(t);
        }
        return out;
    }

    /**
     * READINESS: is the active goal achievable now?
     *
     * @param unmetPreconditions the predecessors that are not done yet
     *                           (empty ⇒ the goal is ready)
     */
    public static Readiness readiness(List<String> unmetPreconditions) {
        if (unmetPreconditions == null || unmetPreconditions.isEmpty()) {
            return new Readiness(true, "no unmet precondition");
        }
        StringBuilder sb = new StringBuilder();
        for (String p : unmetPreconditions) {
            if (sb.length() > 0) sb.append(", ");
            sb.append('"').append(truncate(p, 40)).append('"');
        }
        return new Readiness(false, "not done yet: " + sb);
    }

    /**
     * The typed diagnosis for the current state.
     *
     * <p>★ EVERY OPERATION MUST BE ONE THE ENGINE CAN ACTUALLY CARRY
     * OUT ★ a diagnosis that recommends something the engine cannot do
     * is a diagnosis that changes nothing. The mapping is:
     * <ul>
     *   <li>{@link FailureType#WRONG_SUBGOAL} →
     *       {@link Operation#BACKTRACK_TO_PARENT} — the engine moves
     *       its chain up to the parent.</li>
     *   <li>{@link FailureType#MISSING_PRECONDITION} →
     *       {@link Operation#PUSH} — the engine pushes the
     *       unfinished predecessor, which it knows by name.</li>
     *   <li>{@link FailureType#WRONG_DECOMPOSITION} →
     *       {@link Operation#POP} — the goal is too coarse; dropping
     *       it lets the parent re-plan it into smaller pieces.</li>
     *   <li>{@link FailureType#NONE} → {@link Operation#RETRY} — the
     *       goal is fine, it is simply slow.</li>
     * </ul>
     *
     * @param alignment the alignment check's verdict
     * @param readiness the readiness check's verdict
     * @param retries   how many times the active goal has been retried
     */
    public static Diagnosis diagnose(Alignment alignment, Readiness readiness, int retries) {
        Alignment al = alignment == null ? new Alignment(true, "") : alignment;
        Readiness rd = readiness == null ? new Readiness(true, "") : readiness;
        if (!al.aligned()) {
            return new Diagnosis(FailureType.WRONG_SUBGOAL,
                    Operation.BACKTRACK_TO_PARENT, al.reason());
        }
        if (!rd.ready()) {
            return new Diagnosis(FailureType.MISSING_PRECONDITION,
                    Operation.PUSH, rd.reason());
        }
        if (retries >= 2) {
            return new Diagnosis(FailureType.WRONG_DECOMPOSITION,
                    Operation.POP,
                    "the same goal has been retried " + retries + " times — it is too coarse");
        }
        return new Diagnosis(FailureType.NONE, Operation.RETRY,
                "the goal is aligned and ready — it is simply taking a long time");
    }

    // ------------------------------------------------------------------
    // vocabulary
    // ------------------------------------------------------------------

    private static final Pattern RUN =
            Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+");

    /** the comparable terms of a goal text. */
    static List<String> terms(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        Matcher m = RUN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String run = m.group();
            if (run.isEmpty()) continue;
            if (Character.UnicodeScript.of(run.charAt(0))
                    == Character.UnicodeScript.HAN) {
                if (run.length() == 1) {
                    addUnique(out, run);
                    continue;
                }
                for (int i = 0; i + 1 < run.length(); i++) {
                    addUnique(out, run.substring(i, i + 2));
                }
            } else {
                if (run.length() < 3) continue;
                addUnique(out, run);
            }
        }
        return out;
    }

    private static void addUnique(List<String> out, String s) {
        if (!out.contains(s)) out.add(s);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
