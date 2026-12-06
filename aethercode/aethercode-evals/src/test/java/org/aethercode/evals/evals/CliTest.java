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

import org.aethercode.evals.evals.Cli.Parsed;
import org.aethercode.evals.evals.Cli.Parser;
import org.aethercode.evals.evals.Cli.ShellRunner;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link Cli} — the unified {@code deepagents-evals} subcommand
 * dispatcher. All subprocess calls are routed through the
 * {@link ShellRunner} seam so these tests run hermetically.
 *
 * <p>R-radar-2: bring {@code aethercode-evals} test count from 0 to 50+.</p>
 */
class CliTest {

    /** Captures {@code main}'s stdout into a String for assertions. */
    private static String captureStdout(CliThunk thunk) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        int rc = thunk.run(out, (cmd, cwd) -> 0);
        out.flush();
        return rc + "||" + buf.toString(StandardCharsets.UTF_8);
    }

    @FunctionalInterface
    private interface CliThunk {
        int run(PrintStream out, ShellRunner runner);
    }

    /* ------------------------- constants ------------------------- */

    @Test
    void exitCodesAreStable() {
        // The Python port documents these exit codes; we lock them in so
        // CI scripts and downstream tooling can rely on the values.
        assertEquals(0, Cli.EXIT_OK);
        assertEquals(1, Cli.EXIT_EVAL_FAILURES);
        assertEquals(2, Cli.EXIT_CONFIG);
        assertEquals(3, Cli.EXIT_NO_REPORTS);
    }

    @Test
    void modelEnvVarConstantIsStable() {
        assertEquals("DEEPAGENTS_EVALS_MODEL", Cli.MODEL_ENV_VAR);
    }

    @Test
    void knownTiersAreBaselineAndHillclimb() {
        assertEquals(List.of("baseline", "hillclimb"), Cli.KNOWN_TIERS);
    }

    /* ------------------------- ShellRunner ------------------------- */

    @Test
    void defaultShellRunnerIsNotNull() {
        assertNotNull(Cli.DEFAULT_SHELL);
    }

    @Test
    void catalogDoesNotInvokeTheShell() {
        // R420a: `catalog` used to shell out to `uv run python
        // scripts/generate_eval_catalog.py` — a script that is not in this
        // repository. It is now generated in Java from the one catalog, so
        // the shell seam must stay untouched.
        AtomicInteger calls = new AtomicInteger();
        ShellRunner recorder = (cmd, cwd) -> {
            calls.incrementAndGet();
            return 0;
        };
        int rc = Cli.main(
                new String[]{"catalog", "--check"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                recorder);
        assertEquals(Cli.EXIT_CONFIG, rc,
                "catalog --check with no EVAL_CATALOG.md on disk is a drift failure");
        assertEquals(0, calls.get(), "catalog must not shell out any more");
    }

    @Test
    void runWithoutTheHarnessReportsTheHarnessAbsent() throws java.io.IOException {
        // R420a: the upstream Python harness is not part of this
        // repository. The command has to SAY so, with its own exit code —
        // not report a failed evaluation (1) and not report success (0).
        // The harness root is given explicitly (and is empty) so the
        // assertion does not depend on the neighbourhood.
        AtomicInteger calls = new AtomicInteger();
        java.nio.file.Path empty = java.nio.file.Files.createTempDirectory("r420a-no-harness");
        int rc = Cli.main(
                new String[]{"run", "--model", "anthropic:claude-sonnet-4-6",
                        "--harness-root", empty.toString()},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> { calls.incrementAndGet(); return 1; });
        assertEquals(Cli.EXIT_HARNESS_ABSENT, rc);
        assertEquals(0, calls.get(), "nothing may be executed when the harness is absent");
    }

    /* ------------------------- arg validation ------------------------- */

    @Test
    void emptyArgvReturnsConfig() {
        int rc = Cli.main(new String[0],
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void unknownCommandReturnsConfig() {
        int rc = Cli.main(new String[]{"banana"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void trialsWithoutTrialsArgReturnsConfig() {
        int rc = Cli.main(new String[]{"trials", "--model", "anthropic:claude-sonnet-4-6"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void runWithoutModelReturnsConfig() {
        int rc = Cli.main(new String[]{"run"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void unknownEvalTierReturnsConfig() {
        int rc = Cli.main(new String[]{
                        "run", "--model", "anthropic:claude-sonnet-4-6", "--eval-tier", "unknown"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void listWithoutTargetReturnsConfig() {
        int rc = Cli.main(new String[]{"list"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void listUnknownTargetReturnsConfig() {
        int rc = Cli.main(new String[]{"list", "frobnicate"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    /* ------------------------- list subcommand ------------------------- */

    @Test
    void listCategoriesTextModePrintsTheCanonicalCatalog() {
        // R420a: the categories come from core.eval.EvalCategories — the
        // ONE catalog — not from the eval module's own (deleted) copy.
        String result = captureStdout((out, runner) -> Cli.main(new String[]{"list", "categories"}, out, runner));
        String[] parts = result.split("\\|\\|", 2);
        int rc = Integer.parseInt(parts[0]);
        String body = parts[1];
        assertEquals(Cli.EXIT_OK, rc);
        for (var c : org.aethercode.core.eval.EvalCategories.all()) {
            assertTrue(body.contains(c.id()),
                    "list categories must contain " + c.id() + " (got: " + body + ")");
            assertTrue(body.contains(c.name()),
                    "list categories must contain " + c.name() + " (got: " + body + ")");
        }
    }

    @Test
    void listCategoriesJsonModeReturnsObjects() {
        String result = captureStdout((out, runner) -> Cli.main(
                new String[]{"list", "categories", "--json"}, out, runner));
        String[] parts = result.split("\\|\\|", 2);
        int rc = Integer.parseInt(parts[0]);
        String body = parts[1].trim();
        assertEquals(Cli.EXIT_OK, rc);
        assertTrue(body.startsWith("["), "json mode emits an array: " + body);
        assertTrue(body.endsWith("]"));
        assertTrue(body.contains("\"A8\""), "array must list the known categories: " + body);
        assertTrue(body.contains("\"weight\""), "rows carry the weight: " + body);
        assertTrue(body.contains("\"hard_floor\""), "rows carry the floor: " + body);
    }

    @Test
    void listTiersEmitsKnownTiers() {
        String result = captureStdout((out, runner) -> Cli.main(new String[]{"list", "tiers"}, out, runner));
        String body = result.split("\\|\\|", 2)[1];
        assertTrue(body.contains("baseline"));
        assertTrue(body.contains("hillclimb"));
    }

    @Test
    void listModelsReturnsTheDaemonRegistry() {
        // R420a: the models come from core.providers.ProviderRegistry — the
        // registry the daemon advertises over `listProviders`. An empty
        // list here would say "this product has no models".
        String result = captureStdout((out, runner) -> Cli.main(new String[]{"list", "models"}, out, runner));
        String[] parts = result.split("\\|\\|", 2);
        assertEquals(Cli.EXIT_OK, Integer.parseInt(parts[0]));
        String body = parts[1];
        assertFalse(body.isBlank(), "list models must print something");
        assertTrue(body.contains("spec"), "the table names the column: " + body);
    }

    @Test
    void listEvalsReturnsTheCorpus() {
        String result = captureStdout((out, runner) -> Cli.main(new String[]{"list", "evals"}, out, runner));
        String[] parts = result.split("\\|\\|", 2);
        assertEquals(Cli.EXIT_OK, Integer.parseInt(parts[0]));
        String body = parts[1];
        assertFalse(body.isBlank(), "list evals must print something");
        assertTrue(body.contains("capability."), "the corpus has capability evals: " + body);
    }

    /* ------------------------- buildSingleTrialArgv ------------------------- */

    @Test
    void buildSingleTrialArgvCarriesModel() {
        Parsed p = new Parsed();
        p.model = "anthropic:claude-sonnet-4-6";
        List<String> argv = Cli.buildSingleTrialArgv(p);
        int modelIdx = argv.indexOf("--model");
        assertTrue(modelIdx >= 0);
        assertEquals("anthropic:claude-sonnet-4-6", argv.get(modelIdx + 1));
    }

    @Test
    void buildSingleTrialArgvCarriesCategoriesAndExcludes() {
        Parsed p = new Parsed();
        p.model = "anthropic:claude-sonnet-4-6";
        p.evalCategory = List.of("memory", "tool_use");
        p.evalCategoryExclude = List.of("long_horizon");
        p.evalTier = List.of("baseline");
        List<String> argv = Cli.buildSingleTrialArgv(p);
        assertTrue(argv.containsAll(List.of("--eval-category", "memory", "--eval-category", "tool_use")),
                argv.toString());
        assertTrue(argv.containsAll(List.of("--eval-category-exclude", "long_horizon")),
                argv.toString());
        assertTrue(argv.containsAll(List.of("--eval-tier", "baseline")), argv.toString());
    }

    @Test
    void buildSingleTrialArgvCarriesReport() {
        // Use a relative path so the assertion is portable across Windows
        // (where Path.of("/tmp/x") renders as "\tmp\x" and the platform
        // separator would otherwise leak into the assertion).
        Parsed p = new Parsed();
        p.model = "anthropic:claude-sonnet-4-6";
        p.report = java.nio.file.Path.of("report.json");
        List<String> argv = Cli.buildSingleTrialArgv(p);
        int idx = argv.indexOf("--evals-report-file");
        assertTrue(idx >= 0, "must include --evals-report-file: " + argv);
        assertEquals("report.json", argv.get(idx + 1));
    }

    @Test
    void buildSingleTrialArgvAppendsPytestExtra() {
        Parsed p = new Parsed();
        p.model = "anthropic:claude-sonnet-4-6";
        p.pytestExtra = new ArrayList<>(List.of("-k", "memory"));
        List<String> argv = Cli.buildSingleTrialArgv(p);
        int k = argv.indexOf("-k");
        assertTrue(k >= 0, "pytest extra args must be appended: " + argv);
        assertEquals("memory", argv.get(k + 1));
    }

    /* ------------------------- validateModel ------------------------- */

    @Test
    void validateModelPrefersArg() {
        // Save/restore the env var so we don't poison the rest of the suite.
        String saved = System.getenv(Cli.MODEL_ENV_VAR);
        try {
            Parsed p = new Parsed();
            p.model = "anthropic:claude-sonnet-4-6";
            Parser parser = Cli.buildParser();
            Cli.validateModel(p, parser);
            assertEquals("anthropic:claude-sonnet-4-6", p.model);
            assertEquals(Cli.EXIT_OK, parser.lastExitCode());
        } finally {
            // env-var is read-only at this point; nothing to undo.
            assertSame(saved, saved); // no-op
        }
    }

    @Test
    void validateModelFallsThroughToErrorWhenNoModelAndNoEnv() {
        // The env var is unset in the test runner; assert the error path.
        String env = System.getenv(Cli.MODEL_ENV_VAR);
        assertTrue(env == null || env.isEmpty(), "test prerequisite: env must be unset");
        Parsed p = new Parsed();
        p.model = null;
        Parser parser = Cli.buildParser();
        Cli.validateModel(p, parser);
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    @Test
    void validateModelFallsThroughToErrorWhenEmptyString() {
        Parsed p = new Parsed();
        p.model = "";
        Parser parser = Cli.buildParser();
        Cli.validateModel(p, parser);
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    /* ------------------------- dryRun ------------------------- */

    @Test
    void runDryRunDoesNotInvokeShellRunner() {
        // R-bugfix-1: the parser no longer pre-enters remainder mode, so
        // --model and --dry-run are parsed normally and dry-run dispatches
        // without invoking the shell. The shell seam is exercised 0 times.
        AtomicInteger calls = new AtomicInteger();
        ShellRunner recorder = (cmd, cwd) -> {
            calls.incrementAndGet();
            return 0;
        };
        int rc = Cli.main(new String[]{
                        "run", "--model", "anthropic:claude-sonnet-4-6", "--dry-run"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                recorder);
        assertEquals(Cli.EXIT_OK, rc,
                "dry-run with a valid model must not invoke the shell and must exit OK");
        assertEquals(0, calls.get(), "no shell call should happen on --dry-run");
    }

    @Test
    void runDryRunJsonModeEmitsObject() {
        // `run --dry-run --json` emits the argv it WOULD have run, as an
        // object. (The catalog command's dry-run now prints the generated
        // document instead — it has no argv any more.)
        String result = captureStdout((out, runner) -> Cli.main(
                new String[]{"run", "--model", "anthropic:claude-sonnet-4-6",
                        "--dry-run", "--json"}, out, runner));
        String[] parts = result.split("\\|\\|", 2);
        assertEquals(Cli.EXIT_OK, Integer.parseInt(parts[0]));
        String body = parts[1].trim();
        assertTrue(body.startsWith("{"), "json dry-run must be an object: " + body);
        assertTrue(body.contains("\"dry_run\""), body);
        assertTrue(body.contains("\"argv\""), body);
    }

    @Test
    void catalogDryRunEmitsTheGeneratedDocument() {
        // R420a: the document is rendered in Java from the one catalog.
        String result = captureStdout((out, runner) -> Cli.main(
                new String[]{"catalog", "--dry-run"}, out, runner));
        String body = result.split("\\|\\|", 2)[1];
        assertTrue(body.contains("EvalCategories"), "the document names its source: " + body);
        assertTrue(body.contains("| A1 |"), "the document lists the categories: " + body);
    }

    @Test
    void radarDryRunEmitsTheLayout() {
        // R420a: the radar layout is computed in Java (Radar), not by a
        // Python chart script that is not in this repository.
        String result = captureStdout((out, runner) -> Cli.main(
                new String[]{"radar", "--toy", "--dry-run"}, out, runner));
        String body = result.split("\\|\\|", 2)[1];
        assertTrue(body.contains("\"categories\""), body);
        assertTrue(body.contains("\"series\""), body);
    }

    @Test
    void modelGroupsDryRunEmitsTheGeneratedDocument() {
        String result = captureStdout((out, runner) -> Cli.main(
                new String[]{"model-groups", "--dry-run"}, out, runner));
        String body = result.split("\\|\\|", 2)[1];
        assertTrue(body.contains("ProviderRegistry"), "the document names its source: " + body);
        assertTrue(body.contains("| model |"), "the document lists the models: " + body);
    }

    /* ------------------------- table rendering ------------------------- */

    @Test
    void displayWidthCountsWideCharactersAsTwoColumns() {
        // R420a: the category names are Chinese, and a CJK ideograph
        // takes TWO terminal columns while String.length() counts one.
        assertEquals(2, Cli.displayWidth("A1"));
        assertEquals(8, Cli.displayWidth("任务规划"));
        assertEquals(8, Cli.displayWidth("多 agent"));
        assertEquals(0, Cli.displayWidth(""));
        assertEquals(0, Cli.displayWidth(null));
    }

    @Test
    void tableColumnsLineUpWhenACellIsWide() {
        // A table padded by String.length() is not a fixed-width table:
        // the columns drift apart exactly where the content is the thing
        // a reader scans.
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        PrintStream out = new PrintStream(buf, true, StandardCharsets.UTF_8);
        Cli.emitTable(
                List.of(Map.of("id", "A1", "name", "任务规划"),
                        Map.of("id", "A10", "name", "workflow")),
                List.of("id", "name"), out);
        out.flush();
        String[] lines = buf.toString(StandardCharsets.UTF_8).split("\\R");
        assertTrue(lines.length >= 4, "header + rule + two rows: " + buf);
        // the prefix before the second column is ASCII in every line, so
        // the character index IS the column offset
        int headerIdx = lines[0].indexOf("name");
        int row1Idx = lines[2].indexOf("任务规划");
        int row2Idx = lines[3].indexOf("workflow");
        assertEquals(headerIdx, row1Idx,
                "every row's second column must start at the same offset: " + buf);
        assertEquals(headerIdx, row2Idx,
                "every row's second column must start at the same offset: " + buf);
    }

    /* ------------------------- listKnownModels ------------------------- */

    @Test
    void listKnownModelsIsNotEmpty() {
        // R420a: this used to be a stub returning [] — the CLI's answer to
        // "which models can I run" was "none", while the daemon was
        // advertising a whole catalogue. It now reads the daemon's own
        // registry.
        List<Map<String, Object>> models = Cli.listKnownModels();
        assertFalse(models.isEmpty(), "the model catalogue must not be empty");
        assertTrue(models.stream().allMatch(m -> m.containsKey("spec")),
                "rows carry a spec: " + models);
        assertTrue(models.stream().anyMatch(m -> m.get("variants") instanceof List<?> v && !v.isEmpty()),
                "every model can run at some quality variant: " + models);
    }

    /* ------------------------- parser unit tests ------------------------- */

    @Test
    void parserReturnsEmptyForUnknownOption() {
        // Use `list` (no remainder) so the parser actually walks the
        // option-parse path instead of capturing everything as remainder.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"list", "categories", "--no-such-flag"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isEmpty());
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    @Test
    void parserRejectsBareShortFlags() {
        // R-bugfix-1: remainder mode is gated on the explicit `--` sentinel
        // now, so a token that doesn't match any declared option is
        // rejected with an "unknown option" error rather than silently
        // captured into pytestExtra.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"run", "-1"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isEmpty(), "unknown short flag must fail to parse");
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    @Test
    void parserCapturesListCategoryTarget() {
        // list has no remainder -> options parse normally, listTarget is set.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"list", "categories", "--json"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        Parsed p = parsed.get();
        assertEquals("list", p.command);
        assertEquals("categories", p.listTarget);
        assertTrue(p.json, "list --json must set the json flag");
    }

    @Test
    void parserParsesCatalogFlags() {
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"catalog", "--check", "--dry-run", "--json"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        Parsed p = parsed.get();
        assertTrue(p.check);
        assertTrue(p.dryRun);
        assertTrue(p.json);
    }

    @Test
    void parserParsesModelGroupsFlags() {
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"model-groups", "--check"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        assertTrue(parsed.get().check);
    }

    @Test
    void parserCapturesAggregateDir() {
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"aggregate", "/tmp/in", "--json"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        Parsed p = parsed.get();
        assertEquals(java.nio.file.Path.of("/tmp/in"), p.aggregateDir);
        assertTrue(p.json);
    }

    @Test
    void parserRequiresAggregateDir() {
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"aggregate"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isEmpty(),
                "aggregate without a directory must fail to parse");
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    @Test
    void parserParsesListModelsWithFilters() {
        // R-bugfix-2: the parser descends into nested subs so `list models`
        // sees the --variant / --provider / --json options declared on the
        // `models` sub-subcommand. Filters must end up on the parsed object.
        // R420a: `--group` (a Python-suite model group) is gone; the Java
        // port's grouping axis is the quality variant.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"list", "models", "--variant", "high", "--provider", "anthropic", "--json"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent(),
                "list models --variant --provider must parse cleanly");
        Parsed p = parsed.get();
        assertEquals("models", p.listTarget);
        assertEquals("high", p.variant);
        assertEquals("anthropic", p.provider);
        assertTrue(p.json);
    }

    @Test
    void parserRejectsTheRemovedGroupOption() {
        // R420a: `--group` filtered on a Python-suite concept this
        // repository does not have. A filter that can never match is
        // worse than no filter, so the option is gone — and saying so is
        // better than accepting it and matching nothing.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"list", "models", "--group", "set0"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isEmpty(), "--group must be rejected");
        assertEquals(Cli.EXIT_CONFIG, parser.lastExitCode());
    }

    @Test
    void parserParsesListEvalsWithCategoryAndKind() {
        // R-bugfix-2: same descent-into-nested-subs fix; --category and
        // --kind on `list evals` are visible to the parser.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"list", "evals", "--category", "A3", "--kind", "capability"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent(), "list evals --category --kind must parse");
        Parsed p = parsed.get();
        assertEquals("evals", p.listTarget);
        assertEquals("A3", p.category);
        assertEquals("capability", p.kind);
    }

    @Test
    void parserGatesRemainderOnDoubleDashSentinel() {
        // R-bugfix-1: the parser only enters remainder mode when it sees
        // the explicit `--` sentinel. Everything before `--` is parsed as
        // declared options; everything after lands in pytestExtra without
        // the `--` itself.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"run", "--", "-k", "memory"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        assertEquals(List.of("-k", "memory"), parsed.get().pytestExtra,
                "`--` toggles remainder mode and is consumed; tokens after it land in pytestExtra");
    }

    @Test
    void parserAcceptsOptionsBeforeDoubleDashRemainder() {
        // R-bugfix-1: options before `--` are parsed normally; the
        // remainder only starts after the sentinel. A real
        // `run --model X --dry-run -- -k memory` invocation must work.
        Parser parser = Cli.buildParser();
        java.util.Optional<Parsed> parsed = parser.parse(
                new String[]{"run", "--model", "anthropic:claude-sonnet-4-6",
                        "--dry-run", "--", "-k", "memory"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertTrue(parsed.isPresent());
        Parsed p = parsed.get();
        assertEquals("anthropic:claude-sonnet-4-6", p.model);
        assertTrue(p.dryRun);
        assertEquals(List.of("-k", "memory"), p.pytestExtra);
    }

    @Test
    void mainReachesDispatchWhenRemainderIsGated() {
        // R-bugfix-1: with `--` triggering remainder, main() reaches
        // cmdRun. cmdRun fails validateModel (no --model), so the
        // expected exit code is EXIT_CONFIG -- not a parse error.
        int rc = Cli.main(
                new String[]{"run", "--", "-k", "memory"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    /* ------------------------- aggregate subcommand ------------------------- */

    @Test
    void aggregateWithoutTheHarnessReportsTheHarnessAbsent() throws java.io.IOException {
        // R420a: the reports `aggregate` reads are written by the upstream
        // harness. Without it there is nothing to aggregate — and an empty
        // aggregate must not be reported as a score. The harness root is
        // given explicitly (and is empty) so the assertion does not depend
        // on what happens to be checked out next to the repository.
        AtomicInteger calls = new AtomicInteger();
        java.nio.file.Path empty = java.nio.file.Files.createTempDirectory("r420a-no-harness");
        int rc = Cli.main(new String[]{
                        "aggregate", "/tmp/in", "--harness-root", empty.toString()},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> { calls.incrementAndGet(); return 0; });
        assertEquals(Cli.EXIT_HARNESS_ABSENT, rc);
        assertEquals(0, calls.get(), "nothing may be executed when the harness is absent");
    }

    @Test
    void aggregateWithTheHarnessInvokesTheShellOnce() throws java.io.IOException {
        // R420a: when the harness IS present the command still works the
        // way it always did — it just has to be told where the harness is.
        AtomicInteger calls = new AtomicInteger();
        java.nio.file.Path harness = java.nio.file.Files.createTempDirectory("r420a-harness");
        try {
            java.nio.file.Files.createDirectories(harness.resolve("scripts"));
            java.nio.file.Files.writeString(harness.resolve("scripts/run_trials.py"), "# stub\n");
            int rc = Cli.main(new String[]{
                            "aggregate", "/tmp/in", "--harness-root", harness.toString()},
                    new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                    (cmd, cwd) -> { calls.incrementAndGet(); return 0; });
            assertEquals(1, calls.get(), "the shell seam is used once");
            assertEquals(Cli.EXIT_OK, rc, "no summary file -> OK (exitCodeFromSummary)");
        } finally {
            deleteTree(harness);
        }
    }

    private static void deleteTree(java.nio.file.Path root) {
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    java.nio.file.Files.deleteIfExists(p);
                } catch (java.io.IOException ignored) {
                    // best effort
                }
            });
        } catch (java.io.IOException ignored) {
            // best effort
        }
    }

    @Test
    void trialsWithMissingTrialsArgFailsBeforeDispatch() {
        // `trials` without --trials must short-circuit in main() and return
        // EXIT_CONFIG (the explicit `--trials is required` check).
        int rc = Cli.main(new String[]{"trials", "--model", "x"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> 0);
        assertEquals(Cli.EXIT_CONFIG, rc);
    }

    @Test
    void trialsDryRunParsesModelAndTrials() {
        // R-bugfix-1: with --model, --trials, and --dry-run all parsed
        // (not swallowed by remainder mode), cmdTrials dispatches into
        // its dry-run path, prints the would-run command, and exits OK
        // without invoking the shell.
        AtomicInteger calls = new AtomicInteger();
        int rc = Cli.main(new String[]{
                        "trials", "--model", "anthropic:claude-sonnet-4-6",
                        "--trials", "3", "--dry-run"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> { calls.incrementAndGet(); return 0; });
        assertEquals(0, calls.get(), "dry-run must not invoke the shell");
        assertEquals(Cli.EXIT_OK, rc);
    }

    @Test
    void trialsWithoutModelStillFails() {
        // R-bugfix-1 sanity: validateModel still fires when --model is
        // missing. (Previously this case was masked by the remainder-mode
        // bug swallowing --model; now we test the genuine missing-model
        // failure path.)
        AtomicInteger calls = new AtomicInteger();
        int rc = Cli.main(new String[]{
                        "trials", "--trials", "3", "--dry-run"},
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (cmd, cwd) -> { calls.incrementAndGet(); return 0; });
        assertEquals(0, calls.get(), "no shell call should happen when validateModel fails");
        assertEquals(Cli.EXIT_CONFIG, rc);
    }
}
