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

package org.aethercode.evals.evals;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Curated tau3-bench subset for probing deep-agent conversation behavior.
 *
 * <p>30 tasks (drawn from telecom + banking_knowledge) stratified by
 * difficulty for a behavior spread, not leaderboard parity.</p>
 *
 * <p>★ R420k: THE TIERING CARRIES ITS PROVENANCE ★ before this round each
 * row was a hand-written tier plus a hand-written sentence
 * ("Banking knowledge-retrieval; Opus 4.8 solved 3/3 rollouts (full
 * timeout) -- reliably passes."). A prose sentence cannot be compared by a
 * tool, and the two provenance slots that actually expire were the two that
 * were missing altogether: <b>which rollout</b> (the draw that produced the
 * outcome) and <b>which reference model</b> (it gets replaced). The
 * timestamp was the third slot and it was missing too — and a timestamp
 * alone would not have fixed anything: it answers "when" and says nothing
 * about "which rollout, which model", so the row would have <b>looked</b>
 * fresh while being stale.</p>
 *
 * <p>⇒ Every row now carries a {@link TieringProvenance}: the reference
 * model, the rollout measurement's identity, when it happened, and the
 * measured outcome. The <b>tier is DERIVED</b> from the outcome
 * ({@link Tier#fromMeasurement}) and the human-readable line is
 * <b>RENDERED</b> from the provenance ({@link SubsetTask#justification()}) ⇒
 * there is exactly ONE place a measurement lives, so the sentence can no
 * longer disagree with the fields.</p>
 *
 * <p>★ AND THE MISSING SLOTS ARE EMPTY, NOT INVENTED ★ the upstream Python
 * module this file is a port of recorded each task's outcome in prose and
 * nothing else — no run id, no date, no artifact — and no copy of that
 * measurement survives anywhere (the upstream checkout is an unpacked
 * archive with no history; the upstream scorecard records EVALUATION runs,
 * not the tiering measurement). ⇒ {@link #ROLLOUT_RUN_ID} and
 * {@link #MEASURED_AT} are therefore <b>null</b>, and the tiering says so
 * out loud through {@link #tieringStatus(Instant)} instead of inventing an
 * id. A row that claims a provenance it does not have is worse than a row
 * that admits it has none.</p>
 *
 * <p>★ WHAT "STALE" MEANS ★ the two slots that expire are the reference
 * model (it gets replaced) and the rollout draw (it gets re-drawn); a
 * timestamp moves on its own and would hide both. ⇒ the status is computed
 * from the provenance, and a reader can ask for it at any moment:
 * {@link #tieringStatus(Instant)}. Living selection still means re-running
 * and re-tiering here — but now a re-tiering that does not record the
 * measurement's identity is visible as such.</p>
 *
 * <p>{@link #includeTasks()} is derived from {@link #tasks()} -- CI reads it
 * via {@code Tau3Subset.includeTasks()}.</p>
 *
 * <p>Java 21 port of {@code deepagents_evals.tau3_subset}.</p>
 */
public final class Tau3Subset {

    /** Source dataset name (sierra-research/tau3-bench). */
    public static final String DATASET = "sierra-research/tau3-bench";

    /**
     * WHO measured the current tiering: the reference model every row was
     * measured against.
     *
     * <p>This is the slot that expires first — when the reference model is
     * replaced, every tier below describes a model nobody evaluates
     * against any more.</p>
     */
    public static final String REFERENCE_MODEL = "anthropic:claude-opus-4-8";

    /**
     * HOW MANY rollouts per task the current measurement ran. The tier is
     * derived from the solved count over this number, so the two can never
     * drift apart.
     */
    public static final int ROLLOUTS_PER_TASK = 3;

    /**
     * ★ WHICH rollout measurement the current tiering came from — AND IT IS
     * NOT KNOWN ★
     *
     * <p>Null means "never recorded", not "not filled in yet". The upstream
     * measurement wrote each task's outcome into a prose string and kept no
     * run id, no artifact and no date; nothing in this repository, in the
     * upstream checkout, or in the upstream scorecard identifies that
     * rollout draw. ⇒ The slot stays empty and the status reports it.</p>
     *
     * <p>★ WHY NOT A PLACEHOLDER ★ a made-up id would be a claim the code
     * cannot back, and it would be indistinguishable from a real one once
     * it is in the file. An empty slot is visible; a wrong one is not.</p>
     */
    public static final String ROLLOUT_RUN_ID = null;

    /**
     * ★ WHEN the current measurement was made — AND IT IS NOT KNOWN ★
     *
     * <p>Null for the same reason as {@link #ROLLOUT_RUN_ID}: the upstream
     * measurement never recorded it. A timestamp here would be the one
     * provenance slot that is easy to invent and useless to compare — it
     * moves on its own, so it would keep the row looking fresh while the
     * model and the rollout draw went stale underneath it.</p>
     */
    public static final Instant MEASURED_AT = null;

    /**
     * How long a tiering stays fresh once its identity IS on record.
     *
     * <p>Six months: a difficulty tiering is a statement about a model's
     * current ability, and a model's ability moves on the scale of months,
     * not days. The cadence only decides when a reader is told the row has
     * aged out; it never decides whether the row is consistent.</p>
     */
    public static final Duration REFRESH_CADENCE = Duration.ofDays(180);

    /** Difficulty tier for a single subset task. */
    public enum Tier {
        EASY("easy"),
        MEDIUM("medium"),
        HARD("hard");

        private final String label;

        Tier(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Tier fromLabel(String label) {
            for (Tier t : values()) {
                if (t.label.equals(label)) {
                    return t;
                }
            }
            throw new IllegalArgumentException("unknown tier: " + label);
        }

        /**
         * ★ R420k: THE TIER IS DERIVED FROM THE MEASUREMENT ★ the rule the
         * class has always documented — 3/3 solved is easy, 1-2/3 is medium,
         * 0/3 is hard — used to be prose that a human applied while editing
         * thirty rows by hand, so a row could disagree with its own
         * outcome and nothing would say so.
         *
         * @param solved rollouts the reference model solved
         * @param total rollouts that were run
         */
        public static Tier fromMeasurement(int solved, int total) {
            if (total <= 0) {
                throw new IllegalArgumentException("rollouts must be positive: " + total);
            }
            if (solved < 0 || solved > total) {
                throw new IllegalArgumentException(
                        "solved must be within 0.." + total + ": " + solved);
            }
            if (solved == total) {
                return EASY;
            }
            if (solved == 0) {
                return HARD;
            }
            return MEDIUM;
        }
    }

    /**
     * ★ R420k: WHERE ONE TIERING MEASUREMENT CAME FROM ★
     *
     * <p>Four provenance facts and the measured outcome, all machine
     * comparable:</p>
     *
     * <ul>
     *   <li>{@code referenceModel} — WHO measured it;</li>
     *   <li>{@code rolloutRunId} — WHICH rollout measurement it was (null:
     *       never recorded);</li>
     *   <li>{@code measuredAt} — WHEN it happened (null: never
     *       recorded);</li>
     *   <li>{@code rollouts} / {@code rolloutsSolved} — the outcome the
     *       tier is derived from.</li>
     * </ul>
     *
     * <p>★ WHY A MISSING SLOT IS A VALUE AND NOT AN ABSENCE ★ the record
     * has to be able to say "this measurement was never identified" in a
     * form a reader and a build can both see. A null is that form; the
     * alternative — leaving the prose to imply it — is exactly the failure
     * this round closes.</p>
     */
    public record TieringProvenance(
            String referenceModel,
            String rolloutRunId,
            Instant measuredAt,
            int rollouts,
            int rolloutsSolved) {

        public TieringProvenance {
            if (referenceModel == null || referenceModel.isBlank()) {
                throw new IllegalArgumentException("referenceModel must be non-blank");
            }
            if (rollouts <= 0) {
                throw new IllegalArgumentException("rollouts must be positive: " + rollouts);
            }
            if (rolloutsSolved < 0 || rolloutsSolved > rollouts) {
                throw new IllegalArgumentException(
                        "rolloutsSolved must be within 0.." + rollouts + ": " + rolloutsSolved);
            }
        }

        /**
         * ★ IS THE MEASUREMENT'S IDENTITY ON RECORD ★ true only when BOTH
         * slots that identify the measurement are filled — the run id AND
         * the date. A tiering with one of them is not attested: it cannot
         * be compared against a re-measurement, and a reader has to be
         * told so.
         */
        public boolean isAttested() {
            return rolloutRunId != null && !rolloutRunId.isBlank() && measuredAt != null;
        }

        /**
         * How old the measurement is at {@code now}, or null when it was
         * never dated.
         */
        public Duration ageAt(Instant now) {
            return measuredAt == null ? null : Duration.between(measuredAt, now);
        }

        /**
         * True when the measurement is older than the given cadence. An
         * undated measurement is never "expired" by this rule — it is
         * unattested, which is a different and stronger statement.
         */
        public boolean isExpiredAt(Instant now, Duration cadence) {
            Duration age = ageAt(now);
            return age != null && age.compareTo(cadence) > 0;
        }
    }

    /**
     * ★ R420k: THE TIERING'S OWN TRUSTWORTHINESS ★ computed, never claimed
     * — a reader asks {@link Tau3Subset#tieringStatus(Instant)} and gets one
     * of three states, each with the reason spelled out.
     */
    public record TieringStatus(State state, String reason) {

        /** How much the current tiering can be trusted, as of a moment. */
        public enum State {
            /** The measurement's identity is on record and it is within the cadence. */
            ATTESTED("attested"),
            /** The measurement's identity was never recorded upstream. */
            UNATTESTED("unattested"),
            /** The identity is on record, but the measurement has aged out. */
            STALE("stale");

            private final String label;

            State(String label) {
                this.label = label;
            }

            public String label() {
                return label;
            }
        }
    }

    /**
     * One curated task: its local id, the tier DERIVED from its measurement,
     * and the measurement's provenance.
     */
    public record SubsetTask(String taskId, Tier tier, TieringProvenance provenance) {
        public SubsetTask {
            // Reject malformed rows at construction time. The module is built
            // entirely of module-level SubsetTask(...) literals, so import
            // doubles as a self-test. `tier` is additionally constrained
            // statically by the Tier enum.
            if (taskId == null || !taskId.startsWith("tau3-")) {
                throw new IllegalArgumentException("task_id must start with 'tau3-': " + taskId);
            }
            if (provenance == null) {
                throw new IllegalArgumentException("provenance must be non-null for " + taskId);
            }
            // ★ R420k: A ROW MAY NOT DISAGREE WITH ITS OWN MEASUREMENT ★ the
            // tier used to be a third hand-written fact next to the outcome;
            // now it is computed from the outcome, so the constructor
            // refuses a tier that the measurement does not support.
            Tier derived = Tier.fromMeasurement(
                    provenance.rolloutsSolved(), provenance.rollouts());
            if (derived != tier) {
                throw new IllegalArgumentException(
                        "tier does not match the measurement for " + taskId
                                + ": " + provenance.rolloutsSolved() + "/"
                                + provenance.rollouts() + " is " + derived
                                + ", not " + tier);
            }
            // ★ AND A ROW MAY NOT BELONG TO A DIFFERENT MEASUREMENT ★ every
            // row of one subset has to come from the same rollout draw, or
            // the difficulty spread is a mixture of two experiments and
            // nobody can say which row came from where.
            if (!Objects.equals(provenance.referenceModel(), REFERENCE_MODEL)
                    || !Objects.equals(provenance.rolloutRunId(), ROLLOUT_RUN_ID)
                    || !Objects.equals(provenance.measuredAt(), MEASURED_AT)
                    || provenance.rollouts() != ROLLOUTS_PER_TASK) {
                throw new IllegalArgumentException(
                        "row does not belong to the current measurement generation: " + taskId);
            }
        }

        /**
         * ★ R420k: THE HUMAN-READABLE LINE IS RENDERED ★ it used to be a
         * hand-written sentence, which meant the measurement lived twice —
         * once in the fields and once in prose — and the two could drift.
         * Now the prose is a rendering of the fields, so it cannot.
         */
        public String justification() {
            int solved = provenance.rolloutsSolved();
            int total = provenance.rollouts();
            String outcome;
            if (solved == total) {
                outcome = "solved " + solved + "/" + total
                        + " rollouts (full timeout) -- reliably passes.";
            } else if (solved == 0) {
                outcome = "solved " + solved + "/" + total + " rollouts -- not solved.";
            } else {
                outcome = "solved " + solved + "/" + total
                        + " rollouts -- passes intermittently.";
            }
            return domainLabel(taskId) + "; " + provenance.referenceModel() + " " + outcome;
        }

        /**
         * The row's domain, read off the task id — the id already names the
         * domain, so a second hand-written copy of it per row would only be
         * another thing that can drift.
         */
        private static String domainLabel(String taskId) {
            if (taskId.startsWith("tau3-telecom")) {
                return "Telecom";
            }
            if (taskId.startsWith("tau3-banking_knowledge")) {
                return "Banking knowledge-retrieval";
            }
            return taskId.substring("tau3-".length());
        }
    }

    private static final List<SubsetTask> TASKS = List.of(
            // --- EASY: solved 3/3 ---
            task("tau3-banking_knowledge-task-050", 3),
            task("tau3-banking_knowledge-task-093", 3),
            // --- MEDIUM: solved 1-2/3 ---
            task("tau3-telecom-service-issue-break-apn-settings-lock-sim-card-pin-overdue-bill-suspension-unseat-sim-card-persona-easy", 2),
            task("tau3-banking_knowledge-task-043", 1),
            task("tau3-banking_knowledge-task-056", 1),
            task("tau3-banking_knowledge-task-072", 1),
            task("tau3-telecom-service-issue-airplane-mode-on-break-apn-settings-contract-end-suspension-unseat-sim-card-persona-easy", 1),
            task("tau3-telecom-service-issue-airplane-mode-on-break-apn-settings-lock-sim-card-pin-overdue-bill-suspension-unseat-sim-card-persona-none", 1),
            task("tau3-telecom-service-issue-airplane-mode-on-lock-sim-card-pin-unseat-sim-card-persona-hard", 1),
            // --- HARD: solved 0/3 ---
            task("tau3-banking_knowledge-task-018", 0),
            task("tau3-banking_knowledge-task-026", 0),
            task("tau3-banking_knowledge-task-029", 0),
            task("tau3-banking_knowledge-task-039", 0),
            task("tau3-banking_knowledge-task-040", 0),
            task("tau3-banking_knowledge-task-048", 0),
            task("tau3-banking_knowledge-task-052", 0),
            task("tau3-banking_knowledge-task-061", 0),
            task("tau3-banking_knowledge-task-064", 0),
            task("tau3-banking_knowledge-task-070", 0),
            task("tau3-banking_knowledge-task-071", 0),
            task("tau3-banking_knowledge-task-073", 0),
            task("tau3-banking_knowledge-task-077", 0),
            task("tau3-banking_knowledge-task-079", 0),
            task("tau3-banking_knowledge-task-080", 0),
            task("tau3-banking_knowledge-task-081", 0),
            task("tau3-banking_knowledge-task-091", 0),
            task("tau3-banking_knowledge-task-096", 0),
            task("tau3-banking_knowledge-task-097", 0),
            task("tau3-telecom-service-issue-airplane-mode-on-break-apn-settings-lock-sim-card-pin-persona-none", 0),
            task("tau3-telecom-service-issue-airplane-mode-on-lock-sim-card-pin-overdue-bill-suspension-unseat-sim-card-persona-easy", 0));

    static {
        // A duplicate task_id would double-weight a task and skew the
        // difficulty distribution while silently passing every len()==30
        // check; reject it at import (a copy-paste slip during re-tiering
        // is the likely cause).
        Set<String> seen = new HashSet<>();
        for (SubsetTask t : TASKS) {
            if (!seen.add(t.taskId())) {
                throw new IllegalStateException("duplicate task_id in TASKS");
            }
        }
    }

    private Tau3Subset() {}

    /**
     * Builds one row of the tiering: the task, the tier DERIVED from its
     * measurement, and the measurement's provenance.
     *
     * <p>The helper exists so that the shared part of the measurement (the
     * reference model, the rollout draw, the date, the rollout count) is
     * written ONCE for the whole subset, while every row still carries the
     * full provenance — a reader or a tool that looks at a single row sees
     * everything it needs to know where that row came from.</p>
     */
    private static SubsetTask task(String taskId, int rolloutsSolved) {
        return new SubsetTask(
                taskId,
                Tier.fromMeasurement(rolloutsSolved, ROLLOUTS_PER_TASK),
                new TieringProvenance(
                        REFERENCE_MODEL, ROLLOUT_RUN_ID, MEASURED_AT,
                        ROLLOUTS_PER_TASK, rolloutsSolved));
    }

    /** Read-only view of the curated task list, in module order. */
    public static List<SubsetTask> tasks() {
        return TASKS;
    }

    /**
     * ★ R420k: HOW MUCH OF THIS TIERING CAN BE TRUSTED, RIGHT NOW ★
     *
     * <p>Three states, and the reason is spelled out in words because the
     * reader is a person deciding whether to trust a difficulty tier:</p>
     *
     * <ul>
     *   <li>{@code ATTESTED} — the measurement's identity is on record and
     *       it is within {@link #REFRESH_CADENCE};</li>
     *   <li>{@code UNATTESTED} — the measurement's identity was never
     *       recorded (the current state: the upstream measurement wrote its
     *       outcomes in prose and kept no run id and no date);</li>
     *   <li>{@code STALE} — the identity is on record, but the measurement
     *       has aged out of the cadence.</li>
     * </ul>
     *
     * <p>★ WHY IT IS COMPUTED AND NOT STATED ★ a status written in prose
     * goes stale exactly the way the tiering did. This one is a function of
     * the provenance and the clock, so it cannot claim to be fresh while
     * the fields underneath it are not.</p>
     */
    public static TieringStatus tieringStatus(Instant now) {
        return statusOf(TASKS.get(0).provenance(), now);
    }

    /**
     * ★ THE STATUS OF ONE MEASUREMENT — a pure function ★ so the rule can
     * be tested on a measurement that IS attested and aged out, which the
     * current tiering cannot be (its identity was never recorded).
     *
     * @param provenance the measurement to judge
     * @param now the moment to judge it at
     */
    public static TieringStatus statusOf(TieringProvenance provenance, Instant now) {
        if (!provenance.isAttested()) {
            return new TieringStatus(
                    TieringStatus.State.UNATTESTED,
                    "the upstream measurement's run id and date were never recorded, so this "
                            + "tiering cannot be compared against a re-measurement");
        }
        if (provenance.isExpiredAt(now, REFRESH_CADENCE)) {
            return new TieringStatus(
                    TieringStatus.State.STALE,
                    "the measurement is older than the refresh cadence of "
                            + REFRESH_CADENCE.toDays() + " days");
        }
        return new TieringStatus(
                TieringStatus.State.ATTESTED,
                "the measurement is identified and within the refresh cadence");
    }

    /**
     * Space-separated Harbor {@code include_tasks} value for the workflow's
     * dataset.
     */
    public static String includeTasks() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < TASKS.size(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(DATASET).append("__").append(TASKS.get(i).taskId());
        }
        return sb.toString();
    }

    /** Tasks of a given tier, in module order. */
    public static List<SubsetTask> tasksByTier(Tier tier) {
        List<SubsetTask> out = new ArrayList<>();
        for (SubsetTask t : TASKS) {
            if (t.tier() == tier) {
                out.add(t);
            }
        }
        return out;
    }
}
