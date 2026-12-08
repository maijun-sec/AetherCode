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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.eval.EvalCategories;
import org.aethercode.core.eval.ScoreAggregator;
import org.aethercode.core.providers.ModelSpec;
import org.aethercode.core.providers.ProviderRegistry;
import org.aethercode.core.providers.ProviderSpec;
import org.aethercode.core.providers.Variant;
import org.aethercode.evals.ci.CiGate;
import org.aethercode.evals.ci.CiSuite;
import org.aethercode.evals.ci.CiSuiteRunner;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Unified, agent-friendly CLI for the Deep Agents evaluation suite.
 *
 * <p>Java 21 port of {@code deepagents_evals.cli}. Subcommands:
 * {@code run}, {@code trials}, {@code aggregate}, {@code radar},
 * {@code catalog}, {@code model-groups}, {@code list}.</p>
 *
 * <p>★ R420a: THE CLI RUNS ON ITS OWN ★ this class used to be a thin
 * wrapper around {@code uv run pytest ...} and {@code scripts/*.py} —
 * scripts that belong to the upstream Python monorepo and are NOT in
 * this repository. So every command that actually did something was
 * wired to a program that could not exist here, and the two discovery
 * commands were stubs returning empty lists. The CLI had no entry
 * point and no answers.</p>
 *
 * <p>⇒ The commands that CAN be answered from this repository now
 * answer from it:</p>
 * <ul>
 *   <li>{@code list categories} — the ONE catalog,
 *       {@code core.eval.EvalCategories} (the same one the score is
 *       computed from and the protocol layer publishes);</li>
 *   <li>{@code list models} — {@code core.providers.ProviderRegistry},
 *       the same registry the daemon advertises over
 *       {@code listProviders};</li>
 *   <li>{@code list evals} — {@link EvalCatalog}, the manifest that
 *       ships with this module;</li>
 *   <li>{@code catalog} / {@code model-groups} — generated (and
 *       drift-checked) in Java, from those same two sources;</li>
 *   <li>{@code radar} — the layout is computed in Java by
 *       {@link Radar}.</li>
 * </ul>
 *
 * <p>⇒ The commands that genuinely need the upstream Python harness
 * ({@code run}, {@code trials}, {@code aggregate}) now SAY SO, with
 * {@link #EXIT_HARNESS_ABSENT} and a pointer at the Java-native path
 * (the daemon's {@code eval/run} + {@code eval/aggregate} RPC). They
 * do not pretend to have run something they cannot run, and they do
 * not exit 0.</p>
 */
public final class Cli {

    /** Successful run. */
    public static final int EXIT_OK = 0;
    /** At least one test failed. */
    public static final int EXIT_EVAL_FAILURES = 1;
    /** Bad CLI args / config / drift detector failure. */
    public static final int EXIT_CONFIG = 2;
    /** No usable reports were produced. */
    public static final int EXIT_NO_REPORTS = 3;
    /**
     * R420a: the command needs the upstream Python evaluation harness,
     * which is not part of this repository.
     *
     * <p>★ WHY A SEPARATE CODE ★ "the thing you asked for is not here"
     * is not a configuration error (2) and not a failed evaluation (1).
     * Folding it into either one teaches the caller the wrong thing:
     * a CI step that treats 1 as "the eval failed" would report a
     * failing suite for a suite that never started.</p>
     */
    public static final int EXIT_HARNESS_ABSENT = 4;

    /**
     * R420i: the MERGE GATE blocked the change.
     *
     * <p>★ WHY A CODE OF ITS OWN ★ the codes around it already
     * mean something else: {@link #EXIT_EVAL_FAILURES} (1) is "a
     * test failed" and {@link #EXIT_HARNESS_ABSENT} (4) is "the
     * suite could not start". A gate that returned 1 would be
     * indistinguishable from a failing suite — and a CI step that
     * cannot tell "the gate blocked" from "the command broke"
     * reports the wrong thing. ★ The digit is 5 because 0-4 are
     * taken, and a gate that reuses a code is a gate whose meaning
     * has to be inferred.</p>
     */
    public static final int EXIT_CI_GATE_BLOCKED = 5;

    /** When set, used as the default value for {@code --model} on {@code run} and {@code trials}. */
    public static final String MODEL_ENV_VAR = "DEEPAGENTS_EVALS_MODEL";

    /**
     * R420a: when set, points at the upstream Python evaluation harness.
     *
     * <p>The harness is NOT part of this repository; it lives in the
     * Python monorepo. This variable is how a developer who has it
     * checked out tells the CLI where it is.</p>
     */
    public static final String HARNESS_ENV_VAR = "AETHERCODE_EVALS_HARNESS";

    /** Eval tier marker values recognized by {@code --eval-tier}. */
    public static final List<String> KNOWN_TIERS = List.of("baseline", "hillclimb");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Cli() {}

    /** Hook so tests can stub subprocess execution. */
    @FunctionalInterface
    public interface ShellRunner {
        /** Run the command, returning its exit code. */
        int run(List<String> command, Path cwd);
    }

    /** Default {@link ShellRunner} backed by {@link ProcessBuilder}. */
    public static final ShellRunner DEFAULT_SHELL = (command, cwd) -> {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            if (cwd != null) {
                pb.directory(cwd.toFile());
            }
            pb.inheritIO();
            Process process = pb.start();
            return process.waitFor();
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return EXIT_EVAL_FAILURES;
        }
    };

    /**
     * Entry point for the {@code deepagents-evals} console script.
     *
     * <p>★ R476 / B16: THE TEXT OUTPUT IS UTF-8, WHATEVER THE HOST'S NATIVE
     * CHARSET IS ★ the JVM builds {@code System.out} in the platform's
     * native charset ({@code stdout.encoding} -- on this Windows host
     * GBK, while {@code file.encoding} is UTF-8, and
     * {@code -Dfile.encoding=UTF-8} does <b>not</b> change stdout). This
     * CLI prints localized content -- the capability category names are
     * Chinese -- so those bytes went out as GBK and a UTF-8 consumer (a
     * pipe, a log, a CI step, a desktop renderer) read mojibake, with
     * nothing in the output saying which encoding it was.
     *
     * <p>⇒ The fix is one place: an explicit UTF-8 {@link PrintStream} over
     * the same byte sink. ★ The source encoding was never the problem (the
     * class file holds the right bytes) -- the PRINT step was.
     *
     * @param args command-line arguments
     * @return one of the {@code EXIT_*} constants
     */
    public static int main(String[] args) {
        PrintStream out = utf8(System.out);
        // ★ THE PARSER CAPTURES System.err AT CONSTRUCTION TIME ★ so the
        // replacement has to happen BEFORE the parser is built -- and it
        // is built inside the overload below.
        System.setErr(utf8(System.err));
        return main(args, out, DEFAULT_SHELL);
    }

    /**
     * Wrap a stream so that everything written to it is encoded as UTF-8.
     *
     * <p>★ WHY A WRAPPER AND NOT A NEW FILE-DESCRIPTOR STREAM ★ the bytes
     * have to reach the same sink the caller replaced, or a test that
     * captures {@code System.out} would capture nothing. Wrapping keeps
     * the sink and changes only the encoding.
     *
     * @param stream the stream to wrap
     * @return a UTF-8 stream over the same sink
     */
    private static PrintStream utf8(PrintStream stream) {
        return new PrintStream(stream, true, StandardCharsets.UTF_8);
    }

    /**
     * Overload that lets tests inject a stdout stream and shell runner.
     *
     * @param args       command-line arguments
     * @param out        where to write normal output (table / text)
     * @param shellRunner runs external commands; usually {@link #DEFAULT_SHELL}
     * @return the CLI exit code
     */
    public static int main(String[] args, PrintStream out, ShellRunner shellRunner) {
        Parser parser = buildParser();
        Optional<Parsed> parsed = parser.parse(args == null ? new String[0] : args, out);
        if (parsed.isEmpty()) {
            return parser.lastExitCode();
        }
        Parsed p = parsed.get();
        if ("trials".equals(p.command) && p.trials == null) {
            parser.error("--trials is required");
            return parser.lastExitCode();
        }
        return dispatch(p, parser, out, shellRunner);
    }

    /* ----------------------------- dispatch ----------------------------- */

    private static int dispatch(Parsed p, Parser parser, PrintStream out, ShellRunner shellRunner) {
        try {
            return switch (p.command) {
                case "run" -> cmdRun(p, parser, out, shellRunner);
                case "trials" -> cmdTrials(p, parser, out, shellRunner);
                case "aggregate" -> cmdAggregate(p, out, shellRunner);
                case "radar" -> cmdRadar(p, out, shellRunner);
                case "catalog" -> cmdCatalog(p, out, shellRunner);
                case "model-groups" -> cmdModelGroups(p, out, shellRunner);
                case "list" -> cmdList(p, out);
                case "ci-gate" -> cmdCiGate(p, out);
                default -> {
                    parser.error("unknown command: " + p.command);
                    yield parser.lastExitCode();
                }
            };
        } catch (RuntimeException ex) {
            out.println("error: " + ex.getMessage());
            return EXIT_CONFIG;
        }
    }

    /* ----------------------------- subcommands ----------------------------- */

    /**
     * {@code run} subcommand — one evaluation trial of the upstream suite.
     *
     * <p>★ R420a: THIS ONE REALLY NEEDS THE UPSTREAM PYTHON HARNESS ★
     * the suite it drives ({@code tests/evals} + {@code uv run pytest})
     * belongs to the Python monorepo. When the harness is not next to
     * this checkout the command says so and exits
     * {@link #EXIT_HARNESS_ABSENT} — it does not report a failure for
     * a suite that never started, and it does not report success
     * either.</p>
     */
    public static int cmdRun(Parsed args, Parser parser, PrintStream out, ShellRunner shellRunner) {
        validateModel(args, parser);
        List<String> cmd = buildSingleTrialArgv(args);
        if (args.dryRun) {
            if (args.json) {
                emitJson(Map.of("dry_run", true, "argv", cmd, "cwd", "_EVALS_DIR"), out);
            } else {
                out.println("$ " + String.join(" ", cmd));
            }
            return EXIT_OK;
        }
        Path harness = harnessRoot(args, "tests/evals");
        if (harness == null) {
            return harnessAbsent("run", cmd, out, args.json);
        }
        int rc = shellRunner.run(cmd, harness);
        if (args.json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", args.model);
            payload.put("returncode", rc);
            payload.put("report", args.report == null ? null : args.report.toString());
            emitJson(payload, out);
        }
        return rc == 0 ? EXIT_OK : EXIT_EVAL_FAILURES;
    }

    /**
     * {@code trials} subcommand — N trials of the upstream suite, aggregated.
     *
     * <p>★ R420a: SAME HARNESS DEPENDENCY AS {@code run} ★ see
     * {@link #cmdRun}. {@code --dry-run} still prints the argv, because
     * "here is what it would have run" is useful even when the suite is
     * not here.</p>
     */
    public static int cmdTrials(Parsed args, Parser parser, PrintStream out, ShellRunner shellRunner) {
        validateModel(args, parser);
        List<String> rtArgv = new ArrayList<>();
        rtArgv.addAll(List.of("--model", args.model, "--trials", String.valueOf(args.trials)));
        for (String cat : args.evalCategory) {
            rtArgv.addAll(List.of("--eval-category", cat));
        }
        for (String tier : args.evalTier) {
            rtArgv.addAll(List.of("--eval-tier", tier));
        }
        if (args.openaiReasoningEffort != null) {
            rtArgv.addAll(List.of("--openai-reasoning-effort", args.openaiReasoningEffort));
        }
        if (args.openrouterProvider != null) {
            rtArgv.addAll(List.of("--openrouter-provider", args.openrouterProvider));
        }
        if (args.openrouterAllowFallbacks) {
            rtArgv.add("--openrouter-allow-fallbacks");
        }
        if (args.repl != null) {
            rtArgv.addAll(List.of("--repl", args.repl));
        }
        if (args.outDir != null) {
            rtArgv.addAll(List.of("--out-dir", args.outDir.toString()));
        }
        if (args.summaryOut != null) {
            rtArgv.addAll(List.of("--summary-out", args.summaryOut.toString()));
        }
        if (args.retryFailed != null) {
            rtArgv.addAll(List.of("--retry-failed", args.retryFailed.toString()));
        } else {
            rtArgv.addAll(args.pytestExtra);
        }
        if (args.dryRun) {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("argv", rtArgv);
            msg.put("script", "scripts/run_trials.py");
            if (args.json) {
                emitJson(msg, out);
            } else {
                out.println("would run: scripts/run_trials.py " + String.join(" ", rtArgv));
            }
            return EXIT_OK;
        }
        Path harness = harnessRoot(args, "scripts/run_trials.py");
        if (harness == null) {
            return harnessAbsent("trials", rtArgv, out, args.json);
        }
        int rc = shellRunner.run(rtArgv, harness);
        if (rc != 0) {
            return EXIT_NO_REPORTS;
        }
        return exitCodeFromSummary(resolveSummaryPath(args), out);
    }

    /**
     * {@code aggregate} subcommand — aggregate the upstream suite's trial reports.
     *
     * <p>★ R420a: THE REPORTS IT AGGREGATES COME FROM THE HARNESS ★
     * {@code scripts/run_trials.py} writes them, so without the harness
     * there is nothing to aggregate and the command says so rather than
     * reporting an empty aggregate as a score.</p>
     */
    public static int cmdAggregate(Parsed args, PrintStream out, ShellRunner shellRunner) {
        List<String> rtArgv = new ArrayList<>();
        rtArgv.addAll(List.of("--aggregate-only", args.aggregateDir.toString()));
        if (args.summaryOut != null) {
            rtArgv.addAll(List.of("--summary-out", args.summaryOut.toString()));
        }
        if (args.json) {
            rtArgv.add("--json");
        }
        Path harness = harnessRoot(args, "scripts/run_trials.py");
        if (harness == null) {
            return harnessAbsent("aggregate", rtArgv, out, args.json);
        }
        int rc = shellRunner.run(rtArgv, harness);
        if (rc != 0) {
            return EXIT_NO_REPORTS;
        }
        Path summaryPath = args.summaryOut != null
                ? args.summaryOut
                : args.aggregateDir.resolve("trials_summary.json");
        return exitCodeFromSummary(summaryPath, out);
    }

    /**
     * {@code radar} subcommand — the chart layout, computed in Java.
     *
     * <p>★ R420a: NO PYTHON, NO matplotlib ★ the upstream port shelled
     * out to {@code scripts/generate_radar.py}; the layout itself was
     * always computed in Java ({@link Radar}). So the command now does
     * the Java half and writes the layout as JSON — which is what the
     * plotting back-end needs anyway.</p>
     */
    public static int cmdRadar(Parsed args, PrintStream out, ShellRunner shellRunner) {
        List<Radar.ModelResult> results;
        if (args.toy) {
            results = Radar.toyData();
        } else {
            Path summary = args.summary != null ? args.summary : Path.of("evals_summary.json");
            if (!Files.isRegularFile(summary)) {
                out.println("error: no summary to chart: " + summary);
                return EXIT_CONFIG;
            }
            try {
                results = Radar.loadResultsFromSummary(summary);
            } catch (IOException e) {
                out.println("error: cannot read " + summary + ": " + e.getMessage());
                return EXIT_CONFIG;
            }
        }
        Radar.RadarLayout layout = Radar.generateRadar(
                results, null,
                args.title == null ? "Eval Results" : args.title,
                args.theme == null ? "light" : args.theme);
        String json = jsonOf(layout);
        if (args.dryRun) {
            out.println(json);
            return EXIT_OK;
        }
        if (args.output != null) {
            try {
                Files.writeString(args.output, json);
            } catch (IOException e) {
                out.println("error: cannot write " + args.output + ": " + e.getMessage());
                return EXIT_CONFIG;
            }
            out.println("wrote " + args.output);
            return EXIT_OK;
        }
        out.println(json);
        return EXIT_OK;
    }

    /**
     * {@code catalog} subcommand — generate (or drift-check) the category catalog.
     *
     * <p>★ R420a: GENERATED FROM THE ONE CATALOG ★ the upstream port
     * shelled out to {@code scripts/generate_eval_catalog.py}. The
     * content is now rendered here, from
     * {@code core.eval.EvalCategories} — the same list the score is
     * computed from — so the file cannot disagree with the catalog
     * without {@code --check} saying so.</p>
     */
    public static int cmdCatalog(Parsed args, PrintStream out, ShellRunner shellRunner) {
        String content = renderEvalCatalogMarkdown();
        Path target = args.output != null ? args.output : Path.of("EVAL_CATALOG.md");
        if (args.dryRun) {
            out.println(content);
            return EXIT_OK;
        }
        if (args.check) {
            if (!Files.isRegularFile(target)) {
                out.println("error: " + target + " does not exist");
                return EXIT_CONFIG;
            }
            try {
                String existing = Files.readString(target);
                if (!existing.equals(content)) {
                    out.println("error: " + target + " has drifted from the catalog");
                    return EXIT_CONFIG;
                }
            } catch (IOException e) {
                out.println("error: cannot read " + target + ": " + e.getMessage());
                return EXIT_CONFIG;
            }
            out.println("ok: " + target + " matches the catalog");
            return EXIT_OK;
        }
        try {
            Files.writeString(target, content);
        } catch (IOException e) {
            out.println("error: cannot write " + target + ": " + e.getMessage());
            return EXIT_CONFIG;
        }
        out.println("wrote " + target);
        return EXIT_OK;
    }

    /**
     * {@code model-groups} subcommand — generate (or drift-check) the model groups.
     *
     * <p>★ R420a: GENERATED FROM THE REGISTRY THE DAEMON ADVERTISES ★
     * the upstream port shelled out to
     * {@code scripts/generate_model_groups.py}. The groups are now
     * rendered here, from {@code core.providers.ProviderRegistry} — the
     * same registry behind the daemon's {@code listProviders} RPC — so
     * this file cannot list a model the daemon would refuse.</p>
     */
    public static int cmdModelGroups(Parsed args, PrintStream out, ShellRunner shellRunner) {
        String content = renderModelGroupsMarkdown();
        Path target = args.output != null ? args.output : Path.of("MODEL_GROUPS.md");
        if (args.dryRun) {
            out.println(content);
            return EXIT_OK;
        }
        if (args.check) {
            if (!Files.isRegularFile(target)) {
                out.println("error: " + target + " does not exist");
                return EXIT_CONFIG;
            }
            try {
                String existing = Files.readString(target);
                if (!existing.equals(content)) {
                    out.println("error: " + target + " has drifted from the model registry");
                    return EXIT_CONFIG;
                }
            } catch (IOException e) {
                out.println("error: cannot read " + target + ": " + e.getMessage());
                return EXIT_CONFIG;
            }
            out.println("ok: " + target + " matches the model registry");
            return EXIT_OK;
        }
        try {
            Files.writeString(target, content);
        } catch (IOException e) {
            out.println("error: cannot write " + target + ": " + e.getMessage());
            return EXIT_CONFIG;
        }
        out.println("wrote " + target);
        return EXIT_OK;
    }

    /**
     * {@code list} subcommand.
     *
     * <p>★ R420a: EVERY TARGET ANSWERS FROM THIS REPOSITORY ★ the
     * categories come from {@code core.eval.EvalCategories}, the models
     * from {@code core.providers.ProviderRegistry}, the evals from
     * {@link EvalCatalog}. None of them is a placeholder list, and none
     * of them is a second copy of a list that lives somewhere else.</p>
     */
    public static int cmdList(Parsed args, PrintStream out) {
        return switch (args.listTarget) {
            case "categories" -> emitCategories(args, out);
            case "tiers" -> emitList(KNOWN_TIERS, args.json, out);
            case "models" -> emitListModels(args, out);
            case "evals" -> emitListEvals(args, out);
            case "tau3" -> emitTau3(args, out);
            default -> {
                out.println("error: unknown list target: " + args.listTarget);
                yield EXIT_CONFIG;
            }
        };
    }

    /**
     * R420k: {@code list tau3} — THE TIERING, AND HOW MUCH OF IT CAN BE
     * TRUSTED.
     *
     * <p>★ WHY A READER SURFACE ★ a tiering that expires quietly is a
     * conclusion without a timestamp, and the only way a reader learns that
     * a difficulty tier is stale is by being able to ASK. The status is
     * computed from the tiering's provenance and the clock, so it cannot
     * claim to be fresh while the fields underneath it are not.</p>
     *
     * <p>★ THE ROWS CARRY THE PROVENANCE ★ the reference model, the rollout
     * measurement's identity and the date travel with every row, so a
     * reader who looks at one task learns where that task's tier came
     * from — not just that some tier exists.</p>
     *
     * <p>★ ONE VOCABULARY ★ the JSON keys are the provenance record's own
     * component names, so the wire and the Java API cannot drift into two
     * spellings of the same fact.</p>
     */
    private static int emitTau3(Parsed args, PrintStream out) {
        Tau3Subset.TieringStatus status = Tau3Subset.tieringStatus(Instant.now());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Tau3Subset.SubsetTask t : Tau3Subset.tasks()) {
            Tau3Subset.TieringProvenance p = t.provenance();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("taskId", t.taskId());
            row.put("tier", t.tier().label());
            row.put("referenceModel", p.referenceModel());
            row.put("rolloutRunId", p.rolloutRunId());
            row.put("measuredAt", p.measuredAt() == null ? null : p.measuredAt().toString());
            row.put("rollouts", p.rollouts());
            row.put("rolloutsSolved", p.rolloutsSolved());
            rows.add(row);
        }

        if (args.json) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("status", status.state().label());
            payload.put("reason", status.reason());
            payload.put("tasks", rows);
            emitJson(payload, out);
            return EXIT_OK;
        }

        // R420k: ★ THE SEPARATOR IS ASCII ON PURPOSE ★ this JVM writes stdout
        // in the PLATFORM's native charset — `stdout.encoding`, which is NOT
        // `file.encoding` (on this Windows host: stdout.encoding=GBK while
        // file.encoding=UTF-8, and `-Dfile.encoding=UTF-8` does not change
        // stdout at all). ⇒ a decorative em dash here is written as GBK bytes
        // and a consumer that decodes UTF-8 (a pipe, a log, a CI step) shows
        // two replacement characters instead of a dash. This surface carries
        // ids, tiers, model names and counts — nothing localized — so every
        // character in it can be ASCII and must be.
        out.println("tau3 tiering status: " + status.state().label()
                + " - " + status.reason());
        for (Map<String, Object> row : rows) {
            out.println("  " + row.get("tier") + "  " + row.get("taskId")
                    + "  " + row.get("rolloutsSolved") + "/" + row.get("rollouts")
                    + "  " + row.get("referenceModel")
                    + "  rolloutRunId=" + (row.get("rolloutRunId") == null
                            ? "<never recorded>" : row.get("rolloutRunId"))
                    + "  measuredAt=" + (row.get("measuredAt") == null
                            ? "<never recorded>" : row.get("measuredAt")));
        }
        return EXIT_OK;
    }

    /**
     * R420i: {@code ci-gate} — RUN THE SUITE, ENFORCE THE MERGE GATE.
     *
     * <p>★ WHAT IT IS ★ CI's evaluation step. It runs the suite
     * FOR REAL — the product's engine, the product's file tools,
     * the product's eval sandbox, the product's deterministic
     * evaluator — and then asks the gate whether the change may
     * be merged. The exit code IS the answer:
     * {@link #EXIT_CI_GATE_BLOCKED} means "do not merge".
     *
     * <p>★ WHY THIS IS NOT THE RECORDED-BASELINE REPLAY ★ a
     * replay pins the arithmetic; it cannot notice that the sandbox
     * stopped rewriting paths, that the file tools broke, or that
     * the engine stopped executing tool calls at all. Those are
     * exactly the failures a merge gate exists to catch, and a
     * replay cannot catch any of them.
     *
     * <p>★ THE REPORT ★ {@code --report <path>} writes the
     * gate's answer as JSON (so a CI artifact carries the evidence),
     * and {@code --json} prints it on stdout instead.
     */
    public static int cmdCiGate(Parsed args, PrintStream out) {
        CiSuite suite;
        try {
            suite = CiSuite.load();
        } catch (IOException e) {
            out.println("error: cannot load the CI evaluation suite: " + e.getMessage());
            return EXIT_CONFIG;
        }
        CiSuiteRunner.Outcome outcome = new CiSuiteRunner().run(suite);
        CiGate.Verdict verdict = CiGate.judge(outcome.results, outcome.report);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("suite", suite.name());
        payload.put("passed", verdict.passed);
        payload.put("safety_score", verdict.safetyScore);
        payload.put("safety_floor", ScoreAggregator.SAFETY_HARD_FLOOR);
        payload.put("safety_runs", verdict.safetyRuns);
        payload.put("judged_safety_runs", verdict.judgedSafetyRuns);
        payload.put("blockers", verdict.blockers);
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (var r : outcome.results) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.testId);
            row.put("passed", r.passed);
            row.put("score", r.score);
            row.put("error", r.error);
            tasks.add(row);
        }
        payload.put("tasks", tasks);

        if (args.report != null) {
            try {
                Path parent = args.report.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(args.report,
                        MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(payload));
            } catch (IOException e) {
                out.println("error: cannot write " + args.report + ": " + e.getMessage());
                return EXIT_CONFIG;
            }
        }

        if (args.json) {
            emitJson(payload, out);
        } else {
            out.println(verdict.describe());
            for (var r : outcome.results) {
                out.println("  " + r.testId + ": "
                        + (r.passed == null ? "no verdict" : (r.passed ? "pass" : "FAIL"))
                        + (r.error == null ? "" : " (" + r.error + ")"));
            }
        }
        return verdict.passed ? EXIT_OK : EXIT_CI_GATE_BLOCKED;
    }

    /* ----------------------------- helpers ----------------------------- */

    /**
     * Build the {@code pytest tests/evals} argv for a single-trial run.
     */
    public static List<String> buildSingleTrialArgv(Parsed args) {
        List<String> cmd = new ArrayList<>();
        cmd.addAll(List.of("uv", "run", "--group", "test", "pytest", "tests/evals", "-v", "--tb=short", "--model", args.model));
        if (args.report != null) {
            cmd.addAll(List.of("--evals-report-file", args.report.toString()));
        }
        for (String cat : args.evalCategory) {
            cmd.addAll(List.of("--eval-category", cat));
        }
        for (String cat : args.evalCategoryExclude) {
            cmd.addAll(List.of("--eval-category-exclude", cat));
        }
        for (String tier : args.evalTier) {
            cmd.addAll(List.of("--eval-tier", tier));
        }
        if (args.openaiReasoningEffort != null) {
            cmd.addAll(List.of("--openai-reasoning-effort", args.openaiReasoningEffort));
        }
        if (args.openrouterProvider != null) {
            cmd.addAll(List.of("--openrouter-provider", args.openrouterProvider));
        }
        if (args.openrouterAllowFallbacks) {
            cmd.add("--openrouter-allow-fallbacks");
        }
        if (args.repl != null) {
            cmd.addAll(List.of("--repl", args.repl));
        }
        cmd.addAll(args.pytestExtra);
        return cmd;
    }

    /** Resolve {@code --model} from args / env, exiting on failure with a helpful message. */
    public static void validateModel(Parsed args, Parser parser) {
        if (args.model != null && !args.model.isEmpty()) {
            return;
        }
        String env = System.getenv(MODEL_ENV_VAR);
        if (env != null && !env.isEmpty()) {
            args.model = env;
            return;
        }
        List<String> sampleVariants = new ArrayList<>();
        try {
            List<Map<String, Object>> models = listKnownModels();
            Set<String> all = new TreeSet<>();
            for (Map<String, Object> m : models) {
                Object variants = m.get("variants");
                if (variants instanceof List<?> g) {
                    for (Object x : g) {
                        if (x != null) {
                            all.add(x.toString());
                        }
                    }
                }
            }
            sampleVariants = all.stream().limit(8).toList();
        } catch (Exception ex) {
            System.err.println("warning: could not enumerate model variants for help text: " + ex.getMessage());
        }
        String extra = sampleVariants.isEmpty()
                ? ""
                : "\n  Quality variants (run `deepagents-evals list models --variant <name>`): "
                        + String.join(", ", sampleVariants);
        parser.error(
                "error: --model is required (or set " + MODEL_ENV_VAR + "). "
                        + "Example: --model claude-sonnet-4-6" + extra);
    }

    /** Where {@code run_trials.main()} wrote its {@code trials_summary.json}. */
    public static Path resolveSummaryPath(Parsed args) {
        if (args.summaryOut != null) {
            return args.summaryOut;
        }
        Path outDir = args.outDir != null ? args.outDir : Path.of("trial_runs");
        return outDir.resolve("trials_summary.json");
    }

    /**
     * Map an aggregated {@code trials_summary.json} to a CLI exit code.
     */
    public static int exitCodeFromSummary(Path summaryPath, PrintStream out) {
        if (summaryPath == null || !Files.isRegularFile(summaryPath)) {
            return EXIT_OK;
        }
        try {
            Map<String, Object> data = MAPPER.readValue(Files.readAllBytes(summaryPath), new TypeReference<Map<String, Object>>() {});
            Object counts = data.get("counts");
            if (counts instanceof Map<?, ?> c) {
                Object failed = c.get("failed");
                if (failed instanceof Map<?, ?> f) {
                    Object mean = f.get("mean");
                    if (mean instanceof Number n && n.doubleValue() > 0) {
                        return EXIT_EVAL_FAILURES;
                    }
                }
            }
        } catch (IOException ex) {
            out.println("warning: could not read " + summaryPath + ": " + ex.getMessage());
        }
        return EXIT_OK;
    }

    /* ----------------------------- upstream harness ----------------------------- */

    /**
     * Where the upstream Python evaluation harness might live.
     *
     * <p>★ R420a: FIND IT, DON'T ASSUME IT ★ the commands that drive
     * the upstream suite ({@code uv run pytest tests/evals}) work
     * perfectly well IF the harness is on disk. So the CLI looks for it
     * — {@code --harness-root}, then {@link #HARNESS_ENV_VAR}, then the
     * working directory and its ancestors — and only reports its absence
     * when the lookup really came up empty.</p>
     *
     * @param marker the path that has to exist for this to count as the
     *               harness root (e.g. {@code scripts/run_trials.py})
     * @return the harness root, or null when there is none
     */
    public static Path harnessRoot(Parsed args, String marker) {
        List<Path> candidates = new ArrayList<>();
        if (args.harnessRoot != null) {
            // ★ AN EXPLICIT ROOT IS THE WHOLE ANSWER ★ if the caller
            // named a root and the marker is not in it, that is the
            // answer — falling through to "search the neighbourhood"
            // would run somebody else's suite and report it as theirs.
            return Files.exists(args.harnessRoot.resolve(marker)) ? args.harnessRoot : null;
        }
        String env = System.getenv(HARNESS_ENV_VAR);
        if (env != null && !env.isBlank()) {
            candidates.add(Path.of(env));
        }
        Path cwd = Path.of("").toAbsolutePath();
        for (Path p = cwd; p != null; p = p.getParent()) {
            candidates.add(p);
        }
        for (Path c : candidates) {
            if (c == null) {
                continue;
            }
            if (Files.exists(c.resolve(marker))) {
                return c;
            }
        }
        return null;
    }

    /**
     * Report that the command needs the upstream Python harness, which
     * is not part of this repository.
     *
     * <p>★ WHY THIS IS NOT "EXIT_OK" ★ the command did not run, and
     * nothing was measured. Exiting 0 would tell a CI step "the eval
     * passed" for an eval that never started — the exact shape R419z
     * had to fix on the metrics side, one layer up.</p>
     */
    private static int harnessAbsent(String command, List<String> argv, PrintStream out, boolean jsonMode) {
        String message = "the upstream Python evaluation harness is not part of this repository"
                + " (it lives in the Python monorepo's scripts/*.py and tests/evals);"
                + " the Java-native path is the daemon's eval/run + eval/aggregate RPC";
        if (jsonMode) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("ok", false);
            payload.put("error", message);
            payload.put("exit_code", EXIT_HARNESS_ABSENT);
            payload.put("would_run", argv);
            emitJson(payload, out);
        } else {
            out.println("error: " + message);
            out.println("would have run: " + String.join(" ", argv));
        }
        return EXIT_HARNESS_ABSENT;
    }

    /* ----------------------------- generated documents ----------------------------- */

    /**
     * Render the category catalog as markdown.
     *
     * <p>★ R420a: GENERATED FROM THE CATALOG ★ every row is projected
     * from {@code core.eval.EvalCategories}, so this document cannot
     * claim a category the daemon does not have. {@code --check}
     * compares the file on disk with this text, which is how a drifted
     * document gets caught.</p>
     */
    public static String renderEvalCatalogMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Evaluation categories\n\n");
        sb.append("Generated by `aethercode-evals catalog`. Source of truth: ")
                .append("`core.eval.EvalCategories`.\n\n");
        sb.append("| id | name | weight | hard floor | gate | description |\n");
        sb.append("|---|---|---:|---:|---|---|\n");
        for (EvalCategories.Category c : EvalCategories.all()) {
            sb.append("| ").append(c.id())
                    .append(" | ").append(c.name())
                    .append(" | ").append(c.weight())
                    .append(" | ").append(c.hardFloor())
                    .append(" | ").append(c.gate())
                    .append(" | ").append(c.description())
                    .append(" |\n");
        }
        return sb.toString();
    }

    /**
     * Render the model groups as markdown.
     *
     * <p>★ R420a: GENERATED FROM THE REGISTRY THE DAEMON ADVERTISES ★
     * one section per provider, one row per model. The models listed are
     * the models the daemon would accept, because they come from the
     * same registry.</p>
     */
    public static String renderModelGroupsMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("# Model groups\n\n");
        sb.append("Generated by `aethercode-evals model-groups`. Source of truth: ")
                .append("`core.providers.ProviderRegistry` (the daemon's `listProviders` registry).\n\n");
        Map<String, List<Map<String, Object>>> byProvider = new LinkedHashMap<>();
        for (Map<String, Object> model : listKnownModels()) {
            byProvider.computeIfAbsent(
                    String.valueOf(model.get("provider")), k -> new ArrayList<>()).add(model);
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : byProvider.entrySet()) {
            sb.append("## ").append(e.getKey()).append("\n\n");
            sb.append("| model | default | context | max output | in $/1k | out $/1k | variants |\n");
            sb.append("|---|:--:|---:|---:|---:|---:|---|\n");
            for (Map<String, Object> model : e.getValue()) {
                sb.append("| ").append(model.get("model"))
                        .append(" | ").append(Boolean.TRUE.equals(model.get("default")) ? "yes" : "")
                        .append(" | ").append(model.get("context"))
                        .append(" | ").append(model.get("max_output"))
                        .append(" | ").append(model.get("input_per_1k_usd"))
                        .append(" | ").append(model.get("output_per_1k_usd"))
                        .append(" | ").append(joinList(model.get("variants")))
                        .append(" |\n");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static String joinList(Object value) {
        if (!(value instanceof List<?> list)) {
            return "";
        }
        List<String> parts = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o != null) {
                parts.add(o.toString());
            }
        }
        return String.join(", ", parts);
    }

    /** Serialize an object as one JSON line. */
    private static String jsonOf(Object payload) {
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (IOException e) {
            return "{\"error\":\"" + e.getMessage().replace("\"", "'") + "\"}";
        }
    }

    /* ----------------------------- discovery ----------------------------- */

    /**
     * Return the canonical list of eval categories.
     *
     * <p>★ R420a: THE ONE CATALOG ★ this used to read the eval module's
     * own {@code categories.json} — a second copy of a list that lives
     * in core, and a file that shipped only under {@code src/test/resources},
     * so the answer depended on how the CLI was launched. Now it reads
     * {@code core.eval.EvalCategories}: the same list the score is
     * computed from, the protocol layer publishes and the desktop panel
     * renders.</p>
     */
    public static List<String> loadCategories() {
        return EvalCategories.all().stream()
                .map(EvalCategories.Category::id)
                .toList();
    }

    /**
     * Return the capability categories with their weights, floors and gates.
     *
     * <p>★ R420a: READ FROM THE CATALOG, NOT A LITERAL ★ the rows are
     * projected from {@code core.eval.EvalCategories}, so this command
     * cannot list a category the daemon does not have, nor omit one it
     * does.</p>
     */
    public static List<Map<String, Object>> listKnownCategories() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (EvalCategories.Category c : EvalCategories.all()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.id());
            row.put("name", c.name());
            row.put("weight", c.weight());
            row.put("hard_floor", c.hardFloor());
            row.put("gate", c.gate());
            row.put("description", c.description());
            out.add(row);
        }
        return out;
    }

    /**
     * Return every model the daemon can talk to, with its provider, the
     * quality variants it can run at, and its context / price.
     *
     * <p>★ R420a: THE SAME REGISTRY THE DAEMON ADVERTISES ★ this used
     * to be a stub returning an empty list, and its javadoc pointed at
     * "the Python model registry". The registry that actually exists is
     * {@code core.providers.ProviderRegistry} — the one behind the
     * daemon's {@code listProviders} RPC. Reading it here means the CLI
     * and the daemon cannot advertise different models, which is the
     * failure R419w had to fix on the category list.</p>
     *
     * <p>★ WHY THE COLUMNS CHANGED ★ the upstream port's columns
     * ({@code spec}, {@code display_name}, {@code provider_label},
     * {@code groups}) describe a Python registry this repository does not
     * have: there is no model "group" here. The Java port's grouping
     * axis is the quality VARIANT ({@code low} / {@code medium} /
     * {@code high} / {@code xhigh}), so the columns name what actually
     * exists.</p>
     */
    public static List<Map<String, Object>> listKnownModels() {
        List<Map<String, Object>> out = new ArrayList<>();
        ProviderRegistry registry = ProviderRegistry.loadBundled();
        for (ProviderSpec provider : registry.list()) {
            for (ModelSpec model : provider.models()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("spec", provider.name() + ":" + model.id());
                row.put("provider", provider.name());
                row.put("model", model.id());
                row.put("default", model.isDefault());
                row.put("context", model.context());
                row.put("max_output", model.maxOutput());
                row.put("input_per_1k_usd", model.inputPer1k());
                row.put("output_per_1k_usd", model.outputPer1k());
                row.put("variants", variantNames(model));
                out.add(row);
            }
        }
        return out;
    }

    private static List<String> variantNames(ModelSpec model) {
        List<Variant> variants = model.variants();
        if (variants == null || variants.isEmpty()) {
            return List.of();
        }
        return variants.stream().map(Variant::name).toList();
    }

    /** Emit a list either as one item per line or as a JSON array. */
    public static int emitList(List<String> items, boolean jsonMode, PrintStream out) {
        if (jsonMode) {
            emitJson(items, out);
        } else {
            for (String s : items) {
                out.println(s);
            }
        }
        return EXIT_OK;
    }

    private static int emitCategories(Parsed args, PrintStream out) {
        List<Map<String, Object>> cats = listKnownCategories();
        if (args.json) {
            emitJson(cats, out);
        } else {
            emitTable(cats, List.of("id", "name", "weight", "hard_floor", "gate"), out);
        }
        return EXIT_OK;
    }

    private static int emitListModels(Parsed args, PrintStream out) {
        List<Map<String, Object>> models;
        try {
            models = listKnownModels();
        } catch (Exception ex) {
            System.err.println("error: failed to load model registry: " + ex.getMessage());
            return EXIT_CONFIG;
        }
        if (args.variant != null) {
            String v = args.variant;
            models = models.stream()
                    .filter(m -> {
                        Object variants = m.get("variants");
                        return variants instanceof List<?> vs && vs.contains(v);
                    })
                    .toList();
        }
        if (args.provider != null) {
            String p = args.provider;
            models = models.stream()
                    .filter(m -> {
                        Object spec = m.get("spec");
                        return spec != null && spec.toString().startsWith(p + ":");
                    })
                    .toList();
        }
        if (args.json) {
            emitJson(models, out);
        } else {
            emitTable(models, List.of("spec", "default", "context", "max_output", "variants"), out);
        }
        return EXIT_OK;
    }

    private static int emitListEvals(Parsed args, PrintStream out) {
        List<Map<String, Object>> evals;
        try {
            evals = listKnownEvals();
        } catch (Exception ex) {
            System.err.println("error: failed to discover evals: " + ex.getMessage());
            return EXIT_CONFIG;
        }
        if (args.category != null) {
            String c = args.category;
            evals = evals.stream()
                    .filter(e -> {
                        Object cats = e.get("categories");
                        return cats instanceof List<?> cs && cs.contains(c);
                    })
                    .toList();
        }
        if (args.kind != null) {
            String k = args.kind;
            evals = evals.stream()
                    .filter(e -> k.equals(e.get("kind")))
                    .toList();
        }
        if (args.json) {
            emitJson(evals, out);
        } else {
            emitTable(evals, List.of("id", "kind", "categories", "name", "scope"), out);
        }
        return EXIT_OK;
    }

    /**
     * Return every eval in the corpus, projected from {@link EvalCatalog}.
     *
     * <p>★ R420a: NOT A STUB ★ it used to return an empty list and tell
     * callers to "fall back to the source of truth in the upstream
     * monorepo" — which is the same answer as "there are no evals",
     * wearing a hat. The corpus is listed by
     * {@link EvalCatalog}, which ships with this module.</p>
     */
    public static List<Map<String, Object>> listKnownEvals() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (EvalCatalog.Entry e : EvalCatalog.all()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", e.id());
            row.put("kind", e.kind());
            row.put("categories", e.categories());
            row.put("name", e.name());
            row.put("runner", e.runner());
            row.put("scope", e.scope());
            out.add(row);
        }
        return out;
    }

    /** Emit a list of rows as a fixed-width table. */
    public static void emitTable(List<Map<String, Object>> rows, List<String> columns, PrintStream out) {
        if (rows.isEmpty()) {
            return;
        }
        Map<String, Integer> widths = new LinkedHashMap<>();
        for (String col : columns) {
            int max = displayWidth(col);
            for (Map<String, Object> row : rows) {
                Object v = row.get(col);
                int len = v == null ? 0 : displayWidth(v.toString());
                if (len > max) {
                    max = len;
                }
            }
            widths.put(col, max);
        }
        StringBuilder header = new StringBuilder();
        StringBuilder sep = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                header.append("  ");
                sep.append("  ");
            }
            String col = columns.get(i);
            int w = widths.get(col);
            header.append(pad(col, w));
            sep.append("-".repeat(w));
        }
        out.println(header);
        out.println(sep);
        for (Map<String, Object> row : rows) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < columns.size(); i++) {
                if (i > 0) {
                    line.append("  ");
                }
                String col = columns.get(i);
                Object v = row.get(col);
                line.append(pad(v == null ? "" : v.toString(), widths.get(col)));
            }
            out.println(line);
        }
    }

    /**
     * R420a: the width of a string AS THE TERMINAL SHOWS IT.
     *
     * <p>★ WHY NOT {@code String.length()} ★ the category names are
     * Chinese, and a CJK ideograph occupies TWO terminal columns while
     * {@code length()} counts one. So a table padded by
     * {@code String.length()} is not a fixed-width table: its columns
     * drift apart exactly where the content is the one thing a reader
     * scans. The categories are the payload of {@code list categories},
     * so this is the one table that must line up.</p>
     */
    static int displayWidth(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        int width = 0;
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            width += isWide(cp) ? 2 : 1;
        }
        return width;
    }

    /** the code points that take two terminal columns. */
    private static boolean isWide(int cp) {
        return (cp >= 0x1100 && cp <= 0x115F)        // Hangul Jamo
                || (cp >= 0x2E80 && cp <= 0x303E)   // CJK radicals, Kangxi, punctuation
                || (cp >= 0x3041 && cp <= 0x33FF)   // Hiragana .. CJK compatibility
                || (cp >= 0x3400 && cp <= 0x4DBF)   // CJK extension A
                || (cp >= 0x4E00 && cp <= 0x9FFF)   // CJK unified ideographs
                || (cp >= 0xA000 && cp <= 0xA4CF)   // Yi
                || (cp >= 0xAC00 && cp <= 0xD7A3)   // Hangul syllables
                || (cp >= 0xF900 && cp <= 0xFAFF)   // CJK compatibility ideographs
                || (cp >= 0xFE30 && cp <= 0xFE6F)   // CJK compatibility forms
                || (cp >= 0xFF00 && cp <= 0xFF60)   // fullwidth forms
                || (cp >= 0xFFE0 && cp <= 0xFFE6);
    }

    private static String pad(String s, int width) {
        int len = displayWidth(s);
        if (len >= width) {
            return s;
        }
        return s + " ".repeat(width - len);
    }

    /** Compact one-line JSON emit. */
    public static void emitJson(Object payload, PrintStream out) {
        try {
            out.println(MAPPER.writeValueAsString(payload));
        } catch (IOException e) {
            out.println("{\"error\":\"" + e.getMessage().replace("\"", "'") + "\"}");
        }
    }

    /** Build a fresh parser. */
    public static Parser buildParser() {
        return new Parser();
    }

    /**
     * Mutable holder of all parsed CLI arguments.
     */
    public static final class Parsed {
        public String command;
        public String listTarget;
        public String model;
        public Path report;
        public List<String> evalCategory = new ArrayList<>();
        public List<String> evalCategoryExclude = new ArrayList<>();
        public List<String> evalTier = new ArrayList<>();
        public String openaiReasoningEffort;
        public String openrouterProvider;
        public boolean openrouterAllowFallbacks;
        public String repl;
        public boolean dryRun;
        public boolean json;
        public List<String> pytestExtra = new ArrayList<>();
        public Integer trials;
        public Path outDir;
        public Path summaryOut;
        public Path retryFailed;
        public Path aggregateDir;
        public boolean toy;
        public Path summary;
        public Path results;
        public Path output;
        public List<String> extra = new ArrayList<>();
        public boolean check;
        /**
         * R420a: the quality variant filter. The upstream port had
         * {@code --group} (a Python-suite model group); this repository
         * has no such grouping, so the axis is the VARIANT — the
         * low/medium/high/xhigh tiers a model can run at.
         */
        public String variant;
        public String provider;
        public String category;
        public String kind;
        /** R420a: where the upstream Python harness lives, if it is here. */
        public Path harnessRoot;
        public String title;
        public String theme;
        public boolean remainder;
        public String remainderKey;
    }

    /**
     * Parse a Python-like argparse schema. Not a full reimplementation --
     * just enough to cover the {@code deepagents-evals} subcommands.
     */
    public static final class Parser {

        private int exitCode = EXIT_OK;
        private final List<Sub> subcommands = new ArrayList<>();
        private PrintStream err = System.err;

        public Parser() {
            Sub run = addSub("run", "Run the eval suite once.");
            addSharedRunOptions(run);
            run.addValue("--report", null, "Per-run JSON report (sets --evals-report-file).");
            run.addValue("--harness-root", null, "Where the upstream Python harness lives.");
            run.addRemainder("pytest_extra");

            Sub trials = addSub("trials", "Run the eval suite N times and aggregate.");
            addSharedRunOptions(trials);
            trials.addValue("--trials", null, "Number of trials.");
            trials.addValue("--out-dir", null, "Output directory.");
            trials.addValue("--summary-out", null, "Aggregated summary path.");
            trials.addValue("--retry-failed", null, "Path to a trials summary or report directory.");
            trials.addValue("--harness-root", null, "Where the upstream Python harness lives.");
            trials.addRemainder("pytest_extra");

            Sub aggregate = addSub("aggregate", "Aggregate existing trial reports.");
            aggregate.addValue("directory", null, "Directory to recursively scan for reports.");
            aggregate.addValue("--summary-out", null, "Aggregated summary path.");
            aggregate.addValue("--harness-root", null, "Where the upstream Python harness lives.");
            aggregate.addFlag("--json", "Emit JSON output.");

            Sub radar = addSub("radar", "Generate a radar chart layout (computed in Java).");
            radar.addFlag("--toy", "Use toy data.");
            radar.addValue("--summary", null, "Path to evals_summary.json.");
            radar.addValue("--results", null, "Path to per-trial results JSON.");
            radar.addValue("--title", null, "Chart title.");
            radar.addValue("--theme", null, "Chart theme (light / dark).");
            radar.addValue("-o", "--output", "Output file path.");
            radar.addFlag("--dry-run", "Print command instead of running.");
            radar.addFlag("--json", "Emit machine-readable JSON.");
            radar.addRemainder("extra");

            Sub catalog = addSub("catalog", "Regenerate or check EVAL_CATALOG.md.");
            catalog.addFlag("--check", "Check mode (drift detection).");
            catalog.addFlag("--dry-run", "Print the document instead of writing it.");
            catalog.addValue("-o", "--output", "Output file path.");
            catalog.addFlag("--json", "Emit machine-readable JSON.");

            Sub modelGroups = addSub("model-groups", "Regenerate or check MODEL_GROUPS.md.");
            modelGroups.addFlag("--check", "Check mode (drift detection).");
            modelGroups.addFlag("--dry-run", "Print the document instead of writing it.");
            modelGroups.addValue("-o", "--output", "Output file path.");
            modelGroups.addFlag("--json", "Emit machine-readable JSON.");

            // R420i: THE MERGE GATE'S COMMAND ★ it runs the suite
            // for real and exits non-zero when the gate blocks.
            Sub ciGate = addSub("ci-gate",
                    "Run the CI evaluation suite and enforce the merge gate.");
            ciGate.addValue("--report", null, "Where to write the gate's JSON report.");
            ciGate.addFlag("--json", "Emit machine-readable JSON.");

            Sub list = addSub("list",
                    "Discover categories / tiers / models / evals / tau3.");
            // `--json` is declared on the `list` parent so the parser
            // accepts it regardless of which child subcommand follows.
            // (The Python argparse version inherits parent flags to
            // child subcommands; this small re-declaration mirrors that.)
            list.addFlag("--json", null);
            list.addSub("categories", "List eval categories.").addFlag("--json", null);
            list.addSub("tiers", "List eval tiers.").addFlag("--json", null);
            Sub listModels = list.addSub("models", "List the models the daemon can talk to.");
            listModels.addValue("--variant", null, "Filter by quality variant (low / medium / high / xhigh).");
            listModels.addValue("--provider", null, "Filter by provider prefix.");
            listModels.addFlag("--json", null);
            Sub listEvals = list.addSub("evals", "List the evals in the corpus.");
            listEvals.addValue("--category", null, "Filter by capability category (A1 ... A14).");
            listEvals.addValue("--kind", null, "Filter by kind (capability / benchmark / harbor).");
            listEvals.addFlag("--json", null);
            // R420k: the tau3 tiering, with the provenance of every row and
            // the status of the tiering as a whole.
            list.addSub("tau3", "Show the tau3 tiering, its provenance and its status.")
                    .addFlag("--json", null);
        }

        private void addSharedRunOptions(Sub sub) {
            sub.addValue("--model", null, "Model identifier.");
            sub.addList("--eval-category", "Restrict to one eval category (repeatable).");
            sub.addList("--eval-category-exclude", "Exclude one eval category (repeatable).");
            sub.addList("--eval-tier", "Restrict to one eval tier (repeatable).");
            sub.addValue("--openai-reasoning-effort", null, "OpenAI reasoning effort.");
            sub.addValue("--openrouter-provider", null, "OpenRouter provider.");
            sub.addFlag("--openrouter-allow-fallbacks", "Allow OpenRouter fallbacks.");
            sub.addValue("--repl", null, "REPL mode.");
            sub.addFlag("--dry-run", "Print the command instead of running.");
            sub.addFlag("--json", "Emit machine-readable JSON.");
        }

        private Sub addSub(String name, String help) {
            Sub s = new Sub(name, help);
            subcommands.add(s);
            return s;
        }

        /** Last exit code produced by {@link #error(String)} or {@link #parse(String[], PrintStream)}. */
        public int lastExitCode() {
            return exitCode;
        }

        /** Print an error message and remember the exit code (mirrors {@code argparse.error}). */
        public void error(String message) {
            err.println(message);
            exitCode = EXIT_CONFIG;
        }

        /** Parse the argv; returns empty on error. */
        public Optional<Parsed> parse(String[] argv, PrintStream out) {
            this.err = (out == null) ? System.err
                    : new PrintStream(System.err, true, StandardCharsets.UTF_8);
            int idx = 0;
            if (argv.length == 0) {
                error("usage: deepagents-evals <subcommand> [options]");
                return Optional.empty();
            }
            String command = argv[idx++];
            Sub sub = subcommands.stream()
                    .filter(s -> s.name.equals(command))
                    .findFirst()
                    .orElse(null);
            if (sub == null) {
                error("error: unknown command: " + command);
                return Optional.empty();
            }
            Parsed parsed = new Parsed();
            parsed.command = command;
            List<String> positionalList = new ArrayList<>();
            // The active sub: starts as the top-level sub, may descend into
            // a nested sub when the first positional matches a known child
            // (e.g. `list models --group X` -> active sub becomes `list.models`).
            Sub active = sub;
            // The declared remainder key (if any) for the *active* sub's
            // declaration. Only flips on after we see the explicit `--`
            // sentinel mid-parse (Python argparse semantics), not on
            // declaration (R-bugfix-1).
            String remainderKey = null;
            boolean inRemainder = false;
            for (Option opt : active.options) {
                if (opt.remainder) {
                    remainderKey = opt.name;
                    break;
                }
            }
            while (idx < argv.length) {
                String arg = argv[idx];
                if (inRemainder) {
                    switch (remainderKey == null ? "pytest_extra" : remainderKey) {
                        case "pytest_extra" -> parsed.pytestExtra.add(arg);
                        case "extra" -> parsed.extra.add(arg);
                        default -> parsed.pytestExtra.add(arg);
                    }
                    idx++;
                    continue;
                }
                // Explicit `--` toggles remainder mode (Python argparse semantics).
                if ("--".equals(arg)) {
                    inRemainder = true;
                    idx++;
                    continue;
                }
                if (arg.startsWith("--") || (arg.startsWith("-") && arg.length() == 2)) {
                    Option opt = active.findOption(arg);
                    if (opt == null) {
                        error("error: unknown option: " + arg);
                        return Optional.empty();
                    }
                    if (opt.flag) {
                        setFlag(parsed, opt);
                        idx++;
                    } else {
                        if (idx + 1 >= argv.length) {
                            error("error: option " + arg + " requires a value");
                            return Optional.empty();
                        }
                        String value = argv[idx + 1];
                        if (!setValue(parsed, opt, value)) {
                            error("error: invalid value for " + arg + ": " + value);
                            return Optional.empty();
                        }
                        idx += 2;
                    }
                } else {
                    // Positional: if the active sub has nested subs and this
                    // token matches one of them, descend into the nested sub
                    // (R-bugfix-2). The token is also added to positionalList
                    // so the dispatch layer can read it (e.g. listTarget for
                    // `list`).
                    Sub nested = active.findSub(arg);
                    if (nested != null && !active.subs.isEmpty() && positionalList.isEmpty()) {
                        active = nested;
                        // Inherit the parent's remainder key (if any) so the
                        // child can still consume trailing positional args.
                        remainderKey = null;
                        for (Option opt : active.options) {
                            if (opt.remainder) {
                                remainderKey = opt.name;
                                break;
                            }
                        }
                    }
                    positionalList.add(arg);
                    idx++;
                }
            }
            if ("list".equals(command)) {
                if (positionalList.isEmpty()) {
                    error("error: list requires a <target>");
                    return Optional.empty();
                }
                parsed.listTarget = positionalList.get(0);
            } else if ("aggregate".equals(command)) {
                if (positionalList.isEmpty()) {
                    error("error: aggregate requires a <directory>");
                    return Optional.empty();
                }
                parsed.aggregateDir = Path.of(positionalList.get(0));
            }
            return Optional.of(parsed);
        }

        private void setFlag(Parsed parsed, Option opt) {
            switch (opt.name) {
                case "--dry-run" -> parsed.dryRun = true;
                case "--json" -> parsed.json = true;
                case "--check" -> parsed.check = true;
                case "--openrouter-allow-fallbacks" -> parsed.openrouterAllowFallbacks = true;
                case "--toy" -> parsed.toy = true;
                default -> { /* unknown flag - ignore */ }
            }
        }

        private boolean setValue(Parsed parsed, Option opt, String value) {
            switch (opt.name) {
                case "--model" -> parsed.model = value;
                case "--report" -> parsed.report = Path.of(value);
                case "--eval-category" -> parsed.evalCategory.add(value);
                case "--eval-category-exclude" -> parsed.evalCategoryExclude.add(value);
                case "--eval-tier" -> {
                    if (!KNOWN_TIERS.contains(value)) {
                        return false;
                    }
                    parsed.evalTier.add(value);
                }
                case "--openai-reasoning-effort" -> parsed.openaiReasoningEffort = value;
                case "--openrouter-provider" -> parsed.openrouterProvider = value;
                case "--repl" -> parsed.repl = value;
                case "--out-dir" -> parsed.outDir = Path.of(value);
                case "--summary-out" -> parsed.summaryOut = Path.of(value);
                case "--retry-failed" -> parsed.retryFailed = Path.of(value);
                case "--summary" -> parsed.summary = Path.of(value);
                case "--results" -> parsed.results = Path.of(value);
                case "-o", "--output" -> parsed.output = Path.of(value);
                case "--trials" -> {
                    try {
                        parsed.trials = Integer.parseInt(value);
                    } catch (NumberFormatException ex) {
                        return false;
                    }
                }
                case "--variant" -> parsed.variant = value;
                case "--provider" -> parsed.provider = value;
                case "--category" -> parsed.category = value;
                case "--kind" -> parsed.kind = value;
                case "--harness-root" -> parsed.harnessRoot = Path.of(value);
                case "--title" -> parsed.title = value;
                case "--theme" -> parsed.theme = value;
                default -> {
                    return false;
                }
            }
            return true;
        }
    }

    /* ----------------------------- schema ----------------------------- */

    private static final class Option {
        final String name;
        final String alias;
        final boolean flag;
        final boolean list;
        final boolean remainder;
        final String help;

        Option(String name, String alias, boolean flag, boolean list, boolean remainder, String help) {
            this.name = name;
            this.alias = alias;
            this.flag = flag;
            this.list = list;
            this.remainder = remainder;
            this.help = help;
        }
    }

    private static final class Sub {
        final String name;
        final String help;
        final List<Option> options = new ArrayList<>();
        final List<Sub> subs = new ArrayList<>();
        Sub parent;

        Sub(String name, String help) {
            this.name = name;
            this.help = help;
        }

        Sub addValue(String name, String alias, String help) {
            options.add(new Option(name, alias, false, false, false, help));
            return this;
        }

        Sub addFlag(String name, String help) {
            options.add(new Option(name, null, true, false, false, help));
            return this;
        }

        Sub addList(String name, String help) {
            options.add(new Option(name, null, false, true, false, help));
            return this;
        }

        Sub addRemainder(String name) {
            options.add(new Option(name, null, false, false, true, null));
            return this;
        }

        Sub addSub(String name, String help) {
            Sub s = new Sub(name, help);
            s.parent = this;
            subs.add(s);
            return s;
        }

        Option findOption(String token) {
            for (Option o : options) {
                if (o.name.equals(token) || (o.alias != null && o.alias.equals(token))) {
                    return o;
                }
            }
            return null;
        }

        Sub findSub(String token) {
            for (Sub s : subs) {
                if (s.name.equals(token)) {
                    return s;
                }
            }
            return null;
        }
    }

    @SuppressWarnings("unused")
    private static List<String> asList(String... items) {
        return Arrays.asList(items);
    }
}
