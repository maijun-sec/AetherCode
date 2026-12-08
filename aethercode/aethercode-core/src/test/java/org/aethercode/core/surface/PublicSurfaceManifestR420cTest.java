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

package org.aethercode.core.surface;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.support.JavaSourceScanner;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420c: THE PUBLIC SURFACE IS DECLARED, NOT DISCOVERED.
 *
 * <p>★ THE PROBLEM ★ documentation OUTSIDE this repository quotes this
 * code verbatim — code blocks, command names, exit codes, RPC method
 * names. When a quoted symbol changes, that document does not break: it
 * keeps compiling, it keeps reading well, and it is quietly describing
 * <b>a spelling that no longer exists</b>. The downstream can only find
 * out afterwards, by diffing every quoted fragment against HEAD.
 *
 * <p>★ WHY NOT "UPSTREAM TELLS DOWNSTREAM" ★ a notification is a
 * promise nobody can check. The thing that CAN be checked is a list:
 * if the list lives here and the build verifies it against the source,
 * then a downstream document can <b>diff the list</b> between two
 * commits and know exactly which symbols moved — without anyone
 * remembering to send a message.
 *
 * <p>★ WHY THIS IS A GATE AND NOT A DOCUMENT ★ a list nobody checks is
 * a second copy of the truth, and a second copy drifts. So the list is
 * compared <b>both ways</b> against the source: a symbol in the code
 * but not in the list is a red build (a new public symbol that nobody
 * was told about), and a symbol in the list but not in the code is also
 * red (the list has become a promise the code does not keep).
 *
 * <p>★ WHAT IS PINNED ★
 * <ul>
 *   <li>the manifest is FOUND (a gate that cannot find its input must
 *       fail loudly, not pass quietly);</li>
 *   <li>every category is non-empty — an empty category makes the
 *       comparison vacuous;</li>
 *   <li>the RPC methods are exactly the ones the protocol registers;</li>
 *   <li>the exit codes are exactly the ones the CLI declares;</li>
 *   <li>the CLI commands and options are exactly the ones the CLI
 *       dispatches / accepts;</li>
 *   <li>the metrics snapshot keys are exactly the ones the snapshot
 *       PUBLISHES (R420l — the extraction used to read the file's String
 *       constants, which covered four names of the published set and one
 *       name that is not a snapshot key at all);</li>
 *   <li>every declared API symbol still exists;</li>
 *   <li>every declared module entry point still exists;</li>
 *   <li>the run's metadata keys are exactly the ones the runner puts into
 *       the run's metadata (R420g - a CLOSED set, so both ways);</li>
 *   <li>and the lists are SORTED, so the diff a downstream reads stays
 *       readable instead of reshuffling on every commit.</li>
 * </ul>
 */
class PublicSurfaceManifestR420cTest {

    /** the manifest, relative to the repository root. */
    private static final String MANIFEST = "public-surface.json";

    private static final String CLI =
            "aethercode/aethercode-evals/src/main/java/org/aethercode/evals/evals/Cli.java";
    private static final String PROTOCOL =
            "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java";
    private static final String METRICS =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java";
    /** R420f: the sandbox's allowlist — a list of TOOL NAMES, and its VALUE moved. */
    private static final String SANDBOX =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/EvalSandbox.java";
    /** R420f: the capability table — coverage is judged BY TOOL NAME. */
    private static final String APPLICABILITY =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/EvalMetricApplicability.java";
    /** R420f: the Harbor adapter's own exit code — NOT the CLI's five. */
    private static final String DRBENCH =
            "aethercode/aethercode-evals/src/main/java/org/aethercode/evals/harbor_adapters/drbench/templates/DrbenchJudge.java";
    /** R420i: the check kinds — a CLOSED set, written in ONE place. */
    private static final String EVALUATOR =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/DeterministicEvaluator.java";
    /** R420g: the run's metadata keys — written HERE and nowhere else. */
    private static final String AGENT_RUNNER =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java";
    /** R420k: the tau3 tiering — the record whose components are the wire names. */
    private static final String TAU3 =
            "aethercode/aethercode-evals/src/main/java/org/aethercode/evals/evals/Tau3Subset.java";
    /** R420m: the intent layer's PROFILE names — a CLOSED set written in ONE place. */
    private static final String PROFILE_REGISTRY =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/profile/ProfileRegistry.java";
    /** R420m: the intent classifier's KIND tokens — a CLOSED set written in ONE place. */
    private static final String INTENT_CLASSIFIER =
            "aethercode/aethercode-core/src/main/java/org/aethercode/core/intent/IntentClassifier.java";
    /** R420m: the HTTP transport's hand-rolled switch — the SECOND registration surface. */
    private static final String HTTP_SERVER =
            "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/http/HttpJsonRpcServer.java";

    /**
     * R420g: the note no longer belongs to one round - it enumerates every
     * category added after the R420c baseline - so the anchor is a phrase,
     * not a round number. A rename of the phrase turns this gate RED (the
     * marker is asserted to be found), it never turns it vacuous.
     */
    private static final String ENUMERATION_ANCHOR =
            "categories added after the R420c baseline are:";

    /**
     * R420f: the categories R420c put in the manifest. Every category BEYOND
     * this set was added later, and the scope note has to NAME each of them —
     * that is how the note stays exhaustive without carrying a count.
     */
    private static final List<String> ORIGINAL_CATEGORIES = List.of(
            "metrics_snapshot_keys", "eval_rpc_methods", "eval_cli_commands",
            "eval_cli_options", "eval_exit_codes", "eval_api", "eval_modules");

    // ------------------------------------------------------------------
    // the manifest itself
    // ------------------------------------------------------------------

    @Test
    void theManifestIsFoundAndEveryCategoryIsNonEmpty() {
        JsonNode categories = manifest().path("categories");

        assertThat(categories.isObject())
                .as("the manifest must have a 'categories' object")
                .isTrue();

        for (String name : List.of("metrics_snapshot_keys", "eval_rpc_methods",
                "eval_cli_commands", "eval_cli_options", "eval_exit_codes",
                "eval_api", "eval_modules",
                "eval_tool_names", "eval_rpc_aliases", "eval_report_fields",
                "eval_exit_codes_harbor", "eval_run_meta_keys",
                "eval_check_kinds", "eval_error_prefixes", "eval_tiering_fields",
                "intent_profile_names", "intent_kind_names",
                "rpc_method_names", "rpc_method_names_not_served",
                "metrics_snapshot_key_symbols", "metrics_fidelity_probe_keys",
                "metrics_memory_fidelity_keys", "metrics_extras_container_keys",
                "permission_risk_levels",
                "eval_tiering_status_fields",
                "eval_tiering_status_states", "eval_tiering_current_status",
                "eval_tiering_constants", "eval_tiering_empty_slots")) {
            JsonNode node = categories.path(name);
            assertThat(node.isMissingNode() || node.isNull())
                    .as("★ THE CATEGORY MUST EXIST ★ the manifest is missing '%s'", name)
                    .isFalse();
            assertThat(node.size())
                    .as("★ THE CATEGORY MUST NOT BE EMPTY ★ an empty '%s' makes every "
                            + "comparison over it vacuous", name)
                    .isGreaterThan(0);
        }
    }

    // ------------------------------------------------------------------
    // the mechanical categories: list == source, BOTH ways
    // ------------------------------------------------------------------

    @Test
    void theRpcMethodsAreExactlyTheOnesTheProtocolRegisters() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile("\"(eval/[A-Za-z]+)\"").matcher(codeOf(PROTOCOL));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(declared("eval_rpc_methods"))
                .as("★ A PUBLIC SYMBOL THAT IS NOT DECLARED IS A SYMBOL NOBODY WAS "
                        + "TOLD ABOUT ★ add it to %s (the downstream diffs that file)",
                        MANIFEST)
                .isEqualTo(new ArrayList<>(fromSource));
    }

    // ------------------------------------------------------------------
    // R420m: the scope grew from the evaluation subsystem to the WHOLE
    // product — the intent layer and the daemon's RPC names are quoted
    // downstream just as much as the eval CLI's commands are.
    // ------------------------------------------------------------------

    /**
     * R420m: THE INTENT LAYER'S PROFILE NAMES ARE A CLOSED SET.
     *
     * <p>★ WHY THIS CATEGORY EXISTS ★ a downstream document spells a profile
     * by name — {@code builder}, {@code researcher}, {@code navigator} — and a
     * renamed profile turns that document into a description of a spelling
     * that no longer exists, without a word of warning. The nine names live
     * in ONE place ({@code ProfileRegistry}'s constants), so the list is a
     * CACHE of that place and the comparison runs in BOTH directions.
     */
    @Test
    void theIntentProfileNamesAreExactlyTheOnesTheRegistryDeclares() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile("new\\s+Profile\\(\\s*\"([^\"]+)\"")
                .matcher(codeOf(PROFILE_REGISTRY));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST SEE SOMETHING ★ if the registry's shape "
                        + "changed, this comparison would be vacuously true")
                .isNotEmpty();

        assertThat(declared("intent_profile_names"))
                .as("★ A PROFILE NAME THAT IS NOT DECLARED IS A NAME NOBODY WAS "
                        + "TOLD ABOUT ★ add it to %s; a name the list names but "
                        + "the registry does not declare is a promise the code "
                        + "does not keep", MANIFEST)
                .isEqualTo(new ArrayList<>(fromSource));
    }

    /**
     * R420m: THE INTENT CLASSIFIER'S KIND TOKENS ARE A CLOSED SET.
     *
     * <p>★ WHY A TOKEN AND NOT THE ENUM CONSTANT ★ the wire carries the
     * second constructor argument ({@code CODE_CHANGE("代码生成",
     * "code_change")}), so {@code code_change} is the token a downstream
     * document quotes. The seven tokens live in ONE place (the enum), so the
     * comparison runs in BOTH directions.
     */
    @Test
    void theIntentKindNamesAreExactlyTheOnesTheClassifierDeclares() {
        Set<String> fromSource = new TreeSet<>();
        String body = enumBody(codeOf(INTENT_CLASSIFIER), "enum Kind");
        Matcher m = Pattern.compile("^\\s+[A-Z_]+\\(\\s*\"[^\"]*\"\\s*,\\s*\"([a-z_][a-z0-9_]*)\"\\s*\\)",
                Pattern.MULTILINE).matcher(body);
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST SEE SOMETHING ★ if the enum's shape "
                        + "changed, this comparison would be vacuously true")
                .isNotEmpty();

        assertThat(declared("intent_kind_names"))
                .as("★ A KIND TOKEN THAT IS NOT DECLARED IS A TOKEN NOBODY WAS "
                        + "TOLD ABOUT ★ add it to %s; a token the list names but "
                        + "the classifier does not declare is a promise the code "
                        + "does not keep", MANIFEST)
                .isEqualTo(new ArrayList<>(fromSource));
    }

    /**
     * R420m: THE DAEMON'S RPC NAMES — THE TWO REGISTRATION SURFACES, BOTH WAYS.
     *
     * <p>★ WHY THIS IS NOT ONE PLACE ★ the daemon registers its methods
     * TWICE: the stdio dispatcher takes {@code dispatcher.register(name, …)}
     * calls, and the HTTP transport runs a hand-rolled {@code switch} over
     * the method name. They are maintained in parallel and they DRIFT —
     * {@code compact/probe} answered on stdio and -32601'd on HTTP for
     * months; {@code listMemoryFiles} answered on HTTP and -32601'd on
     * stdio. A downstream document that quotes a name is quoting something
     * that may only work on the transport its author happened to use.
     *
     * <p>★ AND THE NAMES THAT EXIST BUT ANSWER NOTHING ★ a class that
     * declares {@code registerAll(JsonRpcDispatcher)} but that production
     * code never instantiates registers nothing at all — the R371 shape,
     * where a test that built the object under test made its assertion
     * structurally incapable of failing. Those names are listed too, in
     * their own category, so the downstream can tell a SPELLING from a
     * CAPABILITY.
     */
    @Test
    void theRpcMethodNamesAreExactlyTheOnesTheDaemonServes() {
        Map<String, Set<String>> declaredBy = declaredDispatcherNames();
        Set<String> http = httpCaseLabels();
        Set<String> instantiated = instantiatedClassNames();

        Set<String> notServed = new TreeSet<>();
        for (Map.Entry<String, Set<String>> e : declaredBy.entrySet()) {
            boolean wired = false;
            for (String owner : e.getValue()) {
                if (instantiated.contains(owner)) { wired = true; break; }
            }
            if (!wired) notServed.add(e.getKey());
        }

        Set<String> served = new TreeSet<>(declaredBy.keySet());
        served.addAll(http);
        served.removeAll(notServed);

        assertThat(declared("rpc_method_names"))
                .as("★ THE SERVED SURFACE ★ an RPC name the daemon answers to "
                        + "but the list does not name is a symbol nobody was told "
                        + "about; a name the list names but no transport answers "
                        + "to is a promise the daemon does not keep")
                .isEqualTo(new ArrayList<>(served));

        assertThat(declared("rpc_method_names_not_served"))
                .as("★ THE DECLARED-BUT-DEAD SURFACE ★ a class that production "
                        + "code never instantiates registers nothing, so its names "
                        + "answer -32601 on EVERY transport — the downstream has "
                        + "to be able to tell that apart from a working name")
                .isEqualTo(new ArrayList<>(notServed));

        // the two categories partition the declared surface: no name may be
        // in both, and no name may be in neither.
        Set<String> both = new TreeSet<>(served);
        both.retainAll(notServed);
        assertThat(both).as("a name cannot be served and not served").isEmpty();
    }

    @Test
    void theExitCodesAreExactlyTheOnesTheCliDeclares() {
        Map<String, Integer> fromSource = new TreeMap<>();
        Matcher m = Pattern.compile(
                "public\\s+static\\s+final\\s+int\\s+(EXIT_[A-Z_]+)\\s*=\\s*(\\d+)\\s*;")
                .matcher(codeOf(CLI));
        while (m.find()) fromSource.put(m.group(1), Integer.parseInt(m.group(2)));

        Map<String, Integer> declared = new TreeMap<>();
        manifest().path("categories").path("eval_exit_codes")
                .fields().forEachRemaining(e ->
                        declared.put(e.getKey(), e.getValue().asInt()));

        assertThat(declared)
                .as("an exit code is part of the contract — a client branches on it")
                .isEqualTo(fromSource);
    }

    @Test
    void theHarborExitCodesAreExactlyTheOnesThatAdapterDeclares() {
        Map<String, Integer> fromSource = new TreeMap<>();
        Matcher m = Pattern.compile(
                "public\\s+static\\s+final\\s+int\\s+(EXIT_[A-Z_]+)\\s*=\\s*(\\d+)\\s*;")
                .matcher(codeOf(DRBENCH));
        while (m.find()) fromSource.put(m.group(1), Integer.parseInt(m.group(2)));

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the adapter must still declare "
                        + "its exit code under this name")
                .isNotEmpty();

        Map<String, Integer> declared = new TreeMap<>();
        manifest().path("categories").path("eval_exit_codes_harbor")
                .fields().forEachRemaining(e ->
                        declared.put(e.getKey(), e.getValue().asInt()));

        assertThat(declared)
                .as("★ THIS CATEGORY IS SEPARATE ON PURPOSE ★ EXIT_NOT_SCORED is 2 and "
                        + "the CLI's EXIT_CONFIG is also 2 — same digit, different "
                        + "programs. One flat map would make a downstream read that as a "
                        + "conflict; two categories say what is true, which is that each "
                        + "program picks its own exit codes")
                .isEqualTo(fromSource);
    }

    @Test
    void theCliCommandsAreExactlyTheOnesTheCliDispatches() {
        Set<String> fromSource = new TreeSet<>();
        // ★ R420k: THE METHOD NAME MAY CARRY A DIGIT ★ the pattern used to
        // allow letters only, so a command dispatched by `emitTau3(...)` was
        // INVISIBLE to this comparison — and a gate that cannot see a
        // command cannot tell that the manifest forgot it. The hole was
        // silent in both directions: an undeclared command slipped through,
        // and a declared one looked declared.
        Matcher m = Pattern.compile(
                "case\\s+\"([^\"]+)\"\\s*->\\s*(?:cmd|emit)[A-Za-z0-9]*\\s*\\(")
                .matcher(codeOf(CLI));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the CLI must still dispatch "
                        + "its commands")
                .isNotEmpty();

        assertThat(declared("eval_cli_commands"))
                .as("a command name is what a person types")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    @Test
    void theCliOptionsAreExactlyTheOnesTheCliAccepts() {
        Set<String> fromSource = new TreeSet<>();
        String code = codeOf(CLI);

        // the option switch's labels
        Matcher labels = Pattern.compile("case\\s+((?:\"[^\"]*\"\\s*(?:,\\s*)?)+)\\s*->")
                .matcher(code);
        while (labels.find()) {
            for (String lit : quoted(labels.group(1))) {
                if (lit.startsWith("-")) fromSource.add(lit);
            }
        }
        // and the options each sub-command registers
        Matcher adds = Pattern.compile("addValue\\(").matcher(code);
        while (adds.find()) {
            int end = matchingParen(code, adds.end() - 1);
            for (String lit : quoted(code.substring(adds.end(), end))) {
                if (lit.startsWith("-")) fromSource.add(lit);
            }
        }

        assertThat(declared("eval_cli_options"))
                .as("an option name is what a person types")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    // ------------------------------------------------------------------
    // R420l: THE SNAPSHOT KEYS ARE THE KEYS THE SNAPSHOT PUBLISHES
    // ------------------------------------------------------------------

    /**
     * R420l: the keys {@code MetricsCollector.snapshot()} PUBLISHES, mapped
     * to the constant they are published by — or {@code ""} when they are
     * published as a literal.
     *
     * <p>★ WHY NOT THE CONSTANTS ★ the old extraction read the file's
     * {@code public static final String} declarations. Those cover FOUR names
     * of the published set, and one of the four ({@code aethercode.metrics})
     * is not a snapshot key at all: it is the key the metrics collector is
     * <b>stored under</b> in the context extras. So the category was named
     * after the snapshot's keys while measuring something else ⇒ the
     * thirty-odd names the snapshot really publishes were invisible, and one
     * of them could be renamed without the manifest noticing.
     *
     * <p>The snapshot publishes with {@code put(...)}: most keys as literals,
     * three as constant references — so both spellings are read and the
     * constant references are resolved to their values.
     */
    private static Map<String, String> snapshotPublished() {
        String code = codeOf(METRICS);
        int at = code.indexOf("public Map<String, Object> snapshot()");
        assertThat(at)
                .as("★ THE GATE MUST FIND ITS INPUT ★ MetricsCollector must still declare "
                        + "snapshot()")
                .isGreaterThan(-1);
        int open = code.indexOf('{', at);
        String body = code.substring(open, matchingBrace(code, open) + 1);

        Map<String, String> constants = stringConstants(code);
        Map<String, String> out = new TreeMap<>();
        Matcher m = Pattern
                .compile("m\\.put\\(\\s*(\"[^\"]*\"|[A-Z][A-Z0-9_]*)\\s*,")
                .matcher(body);
        while (m.find()) {
            String arg = m.group(1);
            boolean literal = arg.startsWith("\"");
            String name = literal ? arg.substring(1, arg.length() - 1) : constants.get(arg);
            if (name == null) {
                throw new AssertionError("the snapshot publishes a constant this gate cannot "
                        + "resolve: " + arg);
            }
            out.put(name, literal ? "" : "MetricsCollector." + arg);
        }
        assertThat(out)
                .as("★ THE EXTRACTION MUST SEE SOMETHING ★ an empty extraction would make "
                        + "every comparison over it vacuous")
                .isNotEmpty();
        return out;
    }

    /**
     * R420l: the upstream ruled (2026-12-07) that the two SESSION-SIDE
     * compression-fidelity gauges are not part of the metrics snapshot key
     * list. They are registered in their OWN category instead, so that
     * renaming one of them is still caught — the ruling moves them out of
     * THIS list, it does not make them invisible.
     */
    private static final List<String> SESSION_SIDE_FIDELITY_KEYS =
            List.of("fidelityProbes", "lastFidelityScore");

    /**
     * R469: the MEMORY side's two compression-fidelity gauges.
     *
     * <p>★ WHY THEY ARE IN THEIR OWN CATEGORY TOO ★ they are the same
     * KIND of thing as the session-side pair — the compression policy's
     * own gauges, not ordinary counters — and the session-side ruling
     * (2026-12-07) moved THOSE two out of {@code metrics_snapshot_keys}
     * for exactly that reason. Registering the memory-side ones inside
     * the snapshot-key list would make the manifest say "the transcript
     * side's fidelity gauges are not snapshot keys but the memory side's
     * are", and a reader could not tell why.
     */
    private static final List<String> MEMORY_SIDE_FIDELITY_KEYS =
            List.of("lastMemoryFidelityScore", "memoryFidelityProbes");

    /** Every key the snapshot publishes that is NOT a plain snapshot key. */
    private static final List<String> COMPRESSION_POLICY_GAUGE_KEYS = List.of(
            "fidelityProbes", "lastFidelityScore",
            "lastMemoryFidelityScore", "memoryFidelityProbes");

    @Test
    void theMetricsSnapshotKeysAreExactlyTheOnesTheSnapshotPublishes() {
        Set<String> expected = new TreeSet<>(snapshotPublished().keySet());
        expected.removeAll(SESSION_SIDE_FIDELITY_KEYS);
        expected.removeAll(MEMORY_SIDE_FIDELITY_KEYS);

        assertThat(declared("metrics_snapshot_keys"))
                .as("★ A SNAPSHOT KEY IS A WIRE NAME ★ the value is what a client reads. "
                        + "The old extraction read the file's String CONSTANTS, so the list "
                        + "covered four names of the published set — and one of those four is "
                        + "not a snapshot key at all — while every other published name was "
                        + "invisible: a key the downstream quotes verbatim could be renamed "
                        + "and the manifest would not notice")
                .isEqualTo(new ArrayList<>(expected));
    }

    @Test
    void theMetricsSnapshotKeySymbolsAreExactlyTheOnesPublishedByAConstant() {
        Map<String, String> fromSource = new TreeMap<>();
        for (Map.Entry<String, String> e : snapshotPublished().entrySet()) {
            if (!e.getValue().isEmpty()) fromSource.put(e.getKey(), e.getValue());
        }

        Map<String, String> declared = new TreeMap<>();
        manifest().path("categories").path("metrics_snapshot_key_symbols")
                .fields().forEachRemaining(e -> declared.put(e.getKey(), e.getValue().asText()));

        assertThat(declared)
                .as("★ A KEY WITH A CONSTANT IS A KEY PLUS ITS SYMBOL ★ the downstream quotes "
                        + "the value and needs to know the symbol moved. Most published keys "
                        + "have no constant at all, so the category is the SUBSET that does — "
                        + "it is not the list of published keys")
                .isEqualTo(fromSource);
    }

    @Test
    void theFidelityProbeKeysAreTheSessionSideOnesAndAreStillPublished() {
        assertThat(snapshotPublished().keySet())
                .as("★ THE RULED-OUT PAIR MUST STILL BE PUBLISHED ★ they are not in "
                        + "metrics_snapshot_keys (the upstream ruled on 2026-12-07 that the "
                        + "session-side gauges are not part of it), so their own category is "
                        + "the only place that would notice one of them being renamed")
                .containsAll(SESSION_SIDE_FIDELITY_KEYS);

        assertThat(declared("metrics_fidelity_probe_keys"))
                .as("★ THE PAIR IS ITS OWN CATEGORY ★ it says what the ruling said: they are "
                        + "not snapshot keys, they are the compression policy's own gauges")
                .isEqualTo(new ArrayList<>(new TreeSet<>(SESSION_SIDE_FIDELITY_KEYS)));

        assertThat(declared("metrics_snapshot_keys"))
                .as("★ THE RULED-OUT PAIR MUST NOT BE IN THE SNAPSHOT LIST ★ the ruling was "
                        + "about THIS list")
                .doesNotContainAnyElementsOf(SESSION_SIDE_FIDELITY_KEYS);
    }

    /**
     * R469: the MEMORY side's compression-fidelity gauges are published,
     * they are registered in their own category, and they are not
     * snapshot keys.
     *
     * <p>★ AND THE TWO SIDES ARE NOT THE SAME MEASUREMENT ★ the
     * session-side pair is a MODEL probe; the memory-side pair is a
     * deterministic retention rate. A downstream that quotes one of them
     * has to say which side it is quoting — which is why they are two
     * categories and not one list of four names.
     */
    @Test
    void theMemorySideFidelityKeysAreTheMemorySideOnesAndAreStillPublished() {
        assertThat(snapshotPublished().keySet())
                .as("★ THE MEMORY-SIDE PAIR MUST STILL BE PUBLISHED ★ they are not in "
                        + "metrics_snapshot_keys, so their own category is the only place "
                        + "that would notice one of them being renamed")
                .containsAll(MEMORY_SIDE_FIDELITY_KEYS);

        assertThat(declared("metrics_memory_fidelity_keys"))
                .as("★ THE MEMORY-SIDE PAIR IS ITS OWN CATEGORY ★ it says what it IS: the "
                        + "memory side's compression-policy gauges")
                .isEqualTo(new ArrayList<>(new TreeSet<>(MEMORY_SIDE_FIDELITY_KEYS)));

        assertThat(declared("metrics_snapshot_keys"))
                .as("★ AND THEY MUST NOT BE IN THE SNAPSHOT LIST ★ they are the same KIND of "
                        + "thing as the session-side pair, so they get the same treatment")
                .doesNotContainAnyElementsOf(MEMORY_SIDE_FIDELITY_KEYS);

        assertThat(declared("metrics_fidelity_probe_keys"))
                .as("★ AND THE TWO SIDES MUST NOT OVERLAP ★ a name in both categories would "
                        + "make the two sides indistinguishable in the manifest")
                .doesNotContainAnyElementsOf(MEMORY_SIDE_FIDELITY_KEYS);
    }

    /**
     * R469: the gauge categories together with the snapshot-key list are
     * exactly the published set — the union, and nothing else.
     *
     * <p>★ WHY THIS IS A TEST AND NOT A PROSE CLAIM ★ the peer session
     * read two lists whose names both end in "keys", added them, and got a
     * total that does not exist. The relation has to be checkable, not
     * merely stated.
     */
    @Test
    void thePublishedKeysAreExactlyTheSnapshotKeysPlusTheTwoGaugeCategories() {
        Set<String> union = new TreeSet<>(declared("metrics_snapshot_keys"));
        union.addAll(declared("metrics_fidelity_probe_keys"));
        union.addAll(declared("metrics_memory_fidelity_keys"));

        assertThat(union)
                .as("★ THE UNION IS THE HONEST TOTAL ★ the published set is the snapshot "
                        + "keys PLUS the two compression-policy gauge categories — and the "
                        + "sum of the category SIZES is not that, because the symbol "
                        + "category counts a subset a second way")
                .isEqualTo(snapshotPublished().keySet());

        Set<String> symbolKeys = new TreeSet<>();
        manifest().path("categories").path("metrics_snapshot_key_symbols")
                .fieldNames().forEachRemaining(symbolKeys::add);
        assertThat(symbolKeys)
                .as("★ THE SYMBOL CATEGORY IS A SUBSET ★ it is the same keys spelled a "
                        + "second way, so it must not add to anything")
                .isSubsetOf(union);
    }

    /**
     * R456: the general promise and the exceptions lived in DIFFERENT fields,
     * and the promise did not point at them.
     *
     * <p>★ WHAT HAPPENED ★ the peer session read {@code scope} — the promise
     * that "where a surface is a CLOSED set that can be extracted from the
     * source, the WHOLE set" — compared it with the published snapshot keys,
     * found that {@code metrics_snapshot_keys} is two names short, and
     * concluded that the category is not a closed set, i.e. that the
     * manifest's own wording said it should have been the whole set.
     *
     * <p>★ THE DATA WAS RIGHT ★ the exclusion is real and deliberate (the
     * upstream ruled on 2026-12-07), it IS declared — in
     * {@code scope_note_added_after_r420c} — and it is already enforced in
     * BOTH directions by the two tests above.  The reader simply had no way
     * to know that field existed, because the promise did not point at it.
     *
     * <p>⇒ ★ A promise a competent reader can misread is a defect even when
     * everything behind it is right.  So:
     * <ol>
     *   <li>the promise must POINT at the note;</li>
     *   <li>the note must name the excluded NAMES — prose that says "the
     *       session-side gauges" is not mechanically checkable, and a reader
     *       diffing this file has to be able to identify the exception
     *       without reading the ruling;</li>
     *   <li>and it must not COUNT them (a count drifts — the note already
     *       had a "three categories" that drifted once).</li>
     * </ol>
     */
    @Test
    void theScopePointsAtTheNoteWhereTheExceptionsAreNamed() {
        String scope = manifest().path("scope").asText();
        String note = manifest().path("scope_note_added_after_r420c").asText();

        assertThat(scope)
                .as("★ THE PROMISE MUST POINT AT THE EXCEPTIONS ★ a reader of "
                        + "`scope` alone must be able to find where a category "
                        + "deliberately excludes a name — otherwise the promise "
                        + "reads as 'this category is the whole published set' "
                        + "and the reader reaches a wrong conclusion about the "
                        + "manifest's honesty")
                .contains("scope_note_added_after_r420c");

        for (String key : SESSION_SIDE_FIDELITY_KEYS) {
            assertThat(note)
                    .as("★ THE EXCEPTION MUST NAME THE KEY ★ the note says which "
                            + "gauges are excluded; it must also say which KEYS "
                            + "they are, or the exception cannot be identified "
                            + "mechanically from this file")
                    .contains(key);
        }
    }

    @Test
    void theExtrasContainerKeyIsNotASnapshotKey() {
        Map<String, String> constants = stringConstants(codeOf(METRICS));
        String extras = constants.get("EXTRAS_KEY");
        assertThat(extras)
                .as("★ THE GATE MUST FIND ITS INPUT ★ MetricsCollector must still declare "
                        + "EXTRAS_KEY")
                .isNotNull();

        Map<String, String> declared = new TreeMap<>();
        manifest().path("categories").path("metrics_extras_container_keys")
                .fields().forEachRemaining(e -> declared.put(e.getKey(), e.getValue().asText()));

        Map<String, String> fromSource = new TreeMap<>();
        fromSource.put(extras, "MetricsCollector.EXTRAS_KEY");

        assertThat(declared)
                .as("★ THE EXTRAS KEY IS NOT A SNAPSHOT KEY ★ it is the key the metrics "
                        + "collector is STORED under in the context extras; the old category "
                        + "listed it as if it were a published name")
                .isEqualTo(fromSource);

        assertThat(declared("metrics_snapshot_keys"))
                .as("★ AND IT MUST NOT BE IN THE SNAPSHOT LIST EITHER ★ it is not published "
                        + "by snapshot() — putting it there would make the category lie")
                .doesNotContain(extras);
    }

    // ------------------------------------------------------------------
    // R420f: the categories that were MISSING — and one of them was
    // missing a whole DIMENSION, not just a few names
    // ------------------------------------------------------------------

    /**
     * ★ A LIST OF SYMBOLS CANNOT SEE A CHANGE OF VALUE ★ the manifest
     * declared {@code EvalSandbox#DEFAULT_ALLOWED_TOOLS} — the SYMBOL.
     * R420e changed its VALUE (the allowlist grew from five names to
     * seven) and a downstream diffing the manifest saw **nothing**.
     * ⇒ The tool NAMES themselves are quotable, so they are declared as
     * names, and the extraction reads them out of the source in BOTH
     * directions.
     */
    @Test
    void theToolNamesAreExactlyTheOnesTheCapabilityTableAndTheSandboxName() {
        // (1) the names the capability table judges coverage by
        Map<String, String> constants = new TreeMap<>();
        Matcher cm = Pattern.compile(
                "public\\s+static\\s+final\\s+String\\s+([A-Z_]+)\\s*=\\s*\"([^\"]*)\"\\s*;")
                .matcher(codeOf(APPLICABILITY));
        while (cm.find()) constants.put(cm.group(1), cm.group(2));

        Set<String> fromSource = new TreeSet<>();
        for (String value : constants.values()) fromSource.add(value);

        // (2) the names the sandbox allows — the allowlist is written with
        //     a mix of literals and constant references, and BOTH spellings
        //     are the same name ⇒ the references have to be resolved.
        String sandbox = codeOf(SANDBOX);
        int at = sandbox.indexOf("DEFAULT_ALLOWED_TOOLS");
        assertThat(at)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the sandbox must still declare "
                        + "the allowlist under this name")
                .isGreaterThan(-1);
        int open = sandbox.indexOf("(", at);
        int close = matchingParen(sandbox, open);
        String block = sandbox.substring(open + 1, close);
        for (String literal : quoted(block)) fromSource.add(literal);
        Matcher refs = Pattern.compile("EvalMetricApplicability\\.([A-Z_]+)")
                .matcher(block);
        while (refs.find()) {
            String name = refs.group(1);
            assertThat(constants)
                    .as("★ THE ALLOWLIST REFERENCES A CONSTANT THAT DOES NOT EXIST ★ "
                            + "the name cannot be resolved, so it cannot be declared")
                    .containsKey(name);
            fromSource.add(constants.get(name));
        }

        assertThat(declared("eval_tool_names"))
                .as("★ A TOOL NAME IS PART OF THE CONTRACT ★ the capability layer "
                        + "judges coverage BY NAME, so a renamed tool silently changes "
                        + "what 'covered' means — and a downstream quotes these names "
                        + "verbatim. The manifest must list them as names, not only "
                        + "as the symbol that holds them")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    @Test
    void theRpcAliasesAreExactlyTheNonSlashNamesTheProtocolRegisters() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile(
                "\"((?:eval\\.[A-Za-z]+)|evalRunTest|agent\\.run)\"")
                .matcher(codeOf(PROTOCOL));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ a protocol that registers no "
                        + "alias would make the comparison vacuous")
                .isNotEmpty();

        assertThat(declared("eval_rpc_aliases"))
                .as("★ THE SAME ENTRY POINT, ANOTHER SPELLING ★ the protocol registers "
                        + "both 'eval/compare' and 'eval.compare' (and 'evalRunTest', "
                        + "and 'agent.run') — a downstream quotes whichever spelling it "
                        + "saw, so the manifest has to carry them too")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    /**
     * ★ R420g: THE RUN METADATA KEYS ARE A CLOSED SET ⇒ THEY ARE EXTRACTED
     * BOTH WAYS ★ while the report's field names stayed CURATED (they are
     * hundreds and only some of them are quoted), a name the downstream
     * quoted that we had not registered was INVISIBLE to us — that is how
     * {@code sandbox_root} was missed: it is written as a PAIR with
     * {@code sandbox_files}, in the same two places, and only one of the two
     * had been declared.
     *
     * <p>⇒ The repair is structural, not corrective: the run's metadata keys
     * are written in ONE place (the runner's {@code meta} and {@code errMeta}
     * maps), so the set is CLOSED and can be extracted — and R420f already
     * said what to do with a mechanically extractable surface: compare it in
     * BOTH directions, so that a key nobody has quoted yet cannot be renamed
     * unnoticed.
     */
    @Test
    void theRunMetaKeysAreExactlyTheOnesTheRunnerPutsIntoTheRunMetadata() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile("\\b\\w*[Mm]eta\\.put\\(\"([^\"]+)\"")
                .matcher(codeOf(AGENT_RUNNER));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the runner must still put keys "
                        + "into the run's metadata")
                .isNotEmpty();

        assertThat(declared("eval_run_meta_keys"))
                .as("★ A META KEY IS PART OF THE CONTRACT ★ the downstream quotes these "
                        + "names verbatim, and a key that is in the code but not in the "
                        + "manifest is a key NOBODY WAS TOLD ABOUT; the set is closed and "
                        + "extractable, so it is compared in BOTH directions")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    @Test
    void everyDeclaredReportFieldStillExists() {
        JsonNode fields = manifest().path("categories").path("eval_report_fields");
        List<String> missing = new ArrayList<>();

        for (JsonNode entry : fields) {
            String field = entry.path("field").asText();
            String source = entry.path("source").asText();
            if (!codeOf(source).contains(field)) {
                missing.add(field + " (" + source + ")");
            }
        }

        assertThat(missing)
                .as("★ A DECLARED FIELD THAT NO LONGER EXISTS IS A PROMISE THE CODE "
                        + "DOES NOT KEEP ★ the downstream would keep quoting it")
                .isEmpty();
    }

    /**
     * ★ A COUNT IN A DOCUMENT IS A SECOND NUMBER ★ the scope note said
     * "three categories" while R420f added four, and nothing caught it: a
     * count cannot be recomputed from the file it is written in. Both
     * numbers were self-consistent to their own reader — the prose said
     * three, the categories said four — and the build was green.
     *
     * <p>⇒ The repair is structural, not corrective: the note NAMES the
     * categories instead of COUNTING them (a name is checkable, a count
     * is not), the gate derives "which categories are new" from the
     * manifest itself (the R420c seven are the baseline), and the note is
     * forbidden from carrying a count at all.
     *
     * <p>★ AND THE NAMES ARE COMPARED TWO WAYS ★ the first version of
     * this gate only asked "does the note mention this name anywhere?" —
     * which was satisfied by a name that appears in the note's PROSE but
     * is missing from the ENUMERATION. That check passed while the
     * enumeration was wrong, so the enumeration itself is what gets
     * extracted and compared: every new category must be listed in it, and
     * every name in it must be a real category.
     */
    @Test
    void theScopeNoteNamesEveryCategoryAddedAfterTheBaselineAndNeverCountsThem() {
        String note = manifest().path("scope_note_added_after_r420c").asText();

        Set<String> added = new TreeSet<>();
        java.util.Iterator<String> names = manifest().path("categories").fieldNames();
        while (names.hasNext()) added.add(names.next());
        added.removeAll(ORIGINAL_CATEGORIES);

        // the enumeration: the names the note LISTS, not the names it mentions
        int marker = note.indexOf(ENUMERATION_ANCHOR);
        assertThat(marker)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the note must still carry the "
                        + "sentence that enumerates the categories")
                .isGreaterThan(-1);
        String tail = note.substring(marker);
        int colon = tail.indexOf(':');
        int dot = tail.indexOf('.', Math.max(colon, 0));
        assertThat(colon)
                .as("★ THE NOTE MUST ENUMERATE ★ the enumeration is the text between "
                        + "the first ':' and the first '.' after 'R420f added'")
                .isGreaterThan(-1);
        assertThat(dot)
                .as("★ THE NOTE MUST ENUMERATE ★ the enumeration must end at a '.'")
                .isGreaterThan(colon);

        Set<String> enumerated = new TreeSet<>();
        for (String part : tail.substring(colon + 1, dot).split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) enumerated.add(trimmed);
        }

        assertThat(enumerated)
                .as("★ THE ENUMERATION IS THE SCOPE ★ it must list EXACTLY the "
                        + "categories added after the baseline — a category left out is "
                        + "a category whose scope nobody stated, and a name that is "
                        + "not a category is a promise the manifest does not keep")
                .isEqualTo(added);

        Matcher count = Pattern.compile(
                "\\b(one|two|three|four|five|six|seven|eight|nine|ten|[0-9]+)\\s+"
                        + "(?:[A-Za-z][A-Za-z-]*\\s+)?categor(?:y|ies)\\b", Pattern.CASE_INSENSITIVE)
                .matcher(note);
        assertThat(count.find())
                .as("★ THE NOTE MUST NOT COUNT ITS OWN CATEGORIES ★ a count cannot be "
                        + "recomputed from the file it lives in, so it drifts silently — "
                        + "this note said three while four were added. Names are "
                        + "checkable; counts are not. ★ R469: THE MODIFIER IS ALLOWED "
                        + "NOW ★ the first version of this rule only matched 'three "
                        + "categories', so 'the three metrics-key categories' slipped "
                        + "through — a count of the very thing this note is about, "
                        + "hidden behind an adjective")
                .isFalse();

        Matcher keyCount = Pattern.compile(
                "\\b[0-9]+\\s+(?:[A-Za-z][A-Za-z-]*\\s+)?keys\\b", Pattern.CASE_INSENSITIVE)
                .matcher(note);
        assertThat(keyCount.find())
                .as("★ THE NOTE MUST NOT COUNT THE PUBLISHED KEYS ★ the peer session added "
                        + "two lists whose names both end in 'keys' and got a total that "
                        + "does not exist — because the note carried a count that no gate "
                        + "recomputed. The relation is stated in WORDS; the categories "
                        + "carry the names")
                .isFalse();
    }

    /**
     * R420i: THE CHECK KINDS ARE A CLOSED SET, SO BOTH WAYS.
     *
     * <p>★ WHY THIS CATEGORY EXISTS ★ a suite author writes a check
     * kind by NAME into {@code pass_criteria.checks[]} — "tool_denied",
     * not "the refusal check". The names live in ONE place (the
     * evaluator's switch over the kind), so the list is a CACHE of
     * that switch and the comparison runs in BOTH directions: a kind
     * the evaluator knows but the list does not is a kind nobody was
     * told about, and a kind the list names but the evaluator does
     * not is a promise the code does not keep.
     */
    @Test
    void theCheckKindsAreExactlyTheOnesTheEvaluatorKnows() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile("case\\s+\"([a-z_]+)\"\\s*:")
                .matcher(codeOf(EVALUATOR));
        while (m.find()) fromSource.add(m.group(1));

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the evaluator must still declare "
                        + "its check kinds under this shape")
                .isNotEmpty();

        assertThat(declared("eval_check_kinds"))
                .as("a check kind is what a suite author types into the request")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    /**
     * R420j: THE ERROR SLOT'S LITERAL REASON PREFIXES ARE A CLOSED SET ⇒ BOTH WAYS.
     *
     * <p>★ WHY THIS CATEGORY EXISTS ★ the downstream quotes the token
     * {@code sandbox_unavailable} verbatim — it is the PREFIX of the reason
     * string that sits in the run's ERROR slot (the metadata of that branch
     * is EMPTY, so the token is not a key either). R420g said "it is not a
     * field name" — true — and therefore left it unregistered, and the
     * downstream then had to ask whether it counts at all. The answer is
     * YES, but in a category that says what it IS: a literal reason prefix.
     *
     * <p>★ WHY BOTH WAYS ★ the prefix is written in ONE place (the runner's
     * {@code EvalResult} constructions), so the set is closed and
     * mechanically extractable — and R420f's rule for such a surface is a
     * two-way comparison. A token in the code but not in the manifest is a
     * token nobody was told about; a token in the manifest but not in the
     * code is a promise the code does not keep.
     *
     * <p>★ THE DYNAMIC ONE IS NOT REGISTERED ★ the other error-slot reason
     * is an exception class name plus {@code ": "} — not a name anybody can
     * quote, so registering it would be registering a shape, not a surface.
     */
    @Test
    void theErrorReasonPrefixesAreExactlyTheOnesTheRunnerPutsInTheErrorSlot() {
        Set<String> fromSource = new TreeSet<>();
        String code = codeOf(AGENT_RUNNER);

        Matcher calls = Pattern.compile("new EvalResult\\(").matcher(code);
        while (calls.find()) {
            int close = matchingParen(code, calls.end() - 1);
            List<String> args = topLevelArgs(code.substring(calls.end(), close));
            if (args.size() < 9) continue;
            // the error argument is the 9th of the 10-argument form
            Matcher lit = Pattern.compile("\"([a-z][a-z0-9_]*): \"").matcher(args.get(8));
            if (lit.find()) fromSource.add(lit.group(1));
        }

        assertThat(fromSource)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the runner must still put a "
                        + "literal reason prefix into the error slot")
                .isNotEmpty();

        assertThat(declared("eval_error_prefixes"))
                .as("★ A QUOTED TOKEN IS PART OF THE CONTRACT ★ the downstream quotes "
                        + "this prefix verbatim; renaming it would silently break the "
                        + "sentence that quotes it, and nothing else would say so")
                .isEqualTo(new ArrayList<>(fromSource));
    }

    /**
     * ★ R420k: THE TIERING'S WIRE FIELDS ARE A CLOSED SET, AND THEY ARE THE
     * RECORDS' OWN COMPONENT NAMES ★
     *
     * <p>★ WHY THIS CATEGORY EXISTS ★ the downstream quotes the tau3
     * tiering — its rows, their fields, the provenance behind them. A field
     * name that changes in the CLI but not in the record (or the other way
     * round) is two spellings of one fact, and neither copy would look
     * wrong on its own: the CLI would keep emitting the old key while the
     * record declared the new component, and the reader would see a field
     * the Java API does not have.</p>
     *
     * <p>⇒ The check runs BOTH ways against the CLI (the set is closed and
     * written in one place) and then against the two records, whose
     * component names the wire names ARE — with the one exception the gate
     * states explicitly: the nested provenance object is flattened into the
     * row, so it is a component of {@code SubsetTask} but not a field of
     * the row.</p>
     */
    @Test
    void theTieringFieldsAreExactlyTheOnesTheCliWritesAndTheRecordsDeclare() {
        Set<String> fromCli = new TreeSet<>();
        String body = methodBody(codeOf(CLI), "emitTau3(Parsed args, PrintStream out)");
        Matcher puts = Pattern.compile("row\\.put\\(\"([^\"]+)\"").matcher(body);
        while (puts.find()) fromCli.add(puts.group(1));

        assertThat(fromCli)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the CLI must still write the "
                        + "tiering's rows")
                .isNotEmpty();

        assertThat(declared("eval_tiering_fields"))
                .as("★ A FIELD NAME IS A CONTRACT ★ the downstream reads these names "
                        + "off the wire; a name the CLI stopped writing is a name a "
                        + "quoted document would keep describing")
                .isEqualTo(new ArrayList<>(fromCli));

        // and the wire names ARE the records' component names
        List<String[]> task = recordComponents(codeOf(TAU3), "SubsetTask");
        List<String[]> provenance = recordComponents(codeOf(TAU3), "TieringProvenance");
        assertThat(task)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the task record must still "
                        + "declare its components")
                .isNotEmpty();
        assertThat(provenance)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the provenance record must "
                        + "still declare its components")
                .isNotEmpty();

        List<String> expected = new ArrayList<>();
        for (String[] component : task) {
            // the nested provenance object is flattened into the row, so it
            // is a component of the record but not a field of the row
            if (!component[0].equals("TieringProvenance")) {
                expected.add(component[1]);
            }
        }
        for (String[] component : provenance) {
            expected.add(component[1]);
        }
        java.util.Collections.sort(expected);

        assertThat(declared("eval_tiering_fields"))
                .as("★ ONE VOCABULARY ★ the wire names and the record components are "
                        + "one fact written twice; if they drift, the reader sees a "
                        + "field the Java API does not have")
                .isEqualTo(expected);
    }

    /**
     * R441: THE TIERING'S STATUS IS PUBLISHED — ITS NAMES, ITS FIELDS, AND
     * WHAT IT CURRENTLY IS.
     *
     * <p>★ WHY THIS EXISTS ★ the downstream quotes the status verbatim (the
     * evaluation article spells {@code ATTESTED} / {@code UNATTESTED} /
     * {@code STALE} and says the current state reads {@code UNATTESTED}),
     * and until now the manifest registered only the tiering's SYMBOLS ⇒
     * <b>registering a symbol is not registering the block it belongs to</b>:
     * the block also has field names, values and option names. ⇒ a
     * downstream document diffing the manifest could not see the status at
     * all, and a renamed state would be invisible.
     *
     * <p>★ AND THE TWO SPELLINGS ARE BOTH REGISTERED ★ the CLI prints the
     * state's LOWERCASE label while the enum spells the same state in
     * UPPERCASE. A downstream reading the JSON sees one and a downstream
     * reading the source sees the other ⇒ registering only one of them
     * would leave the other a fact nobody was told about ⇒ the category is
     * a MAP: the enum spelling, and the label the CLI prints for it.
     *
     * <p>★ AND THE CURRENT VALUE IS DERIVED, NOT ASSUMED ★ the status is
     * computed from the recorded provenance ({@code tieringStatus(now)}), so
     * the manifest's value follows the provenance: while the rollout run id
     * was never recorded the tiering reads {@code UNATTESTED}, and the day
     * somebody records that measurement the manifest has to move with it ⇒
     * the gate asks for it instead of letting it rot.
     */
    @Test
    void theTieringStatusIsPublishedAndItIsTheOneTheProvenanceImplies() {
        // ① the states -- the enum's own spelling AND the label the CLI prints
        // for it, both ways
        Map<String, String> states = new TreeMap<>();
        Matcher m = Pattern.compile("^\\s+([A-Z_]+)\\(\"([^\"]*)\"\\)[,;]",
                Pattern.MULTILINE).matcher(enumBody(codeOf(TAU3), "enum State"));
        while (m.find()) states.put(m.group(1), m.group(2));

        assertThat(states)
                .as("★ THE GATE MUST SEE SOMETHING ★ if the enum's shape changed, this "
                        + "comparison would be vacuously true")
                .isNotEmpty();

        assertThat(declaredMap("eval_tiering_status_states"))
                .as("★ A STATE NAME IS A CONTRACT ★ the downstream spells these states out "
                        + "loud; a state the map does not name is a state nobody was told "
                        + "about, and a state the map names but the enum does not declare "
                        + "is a promise the code does not keep")
                .isEqualTo(states);

        // ② the status block's own wire fields -- the keys the CLI writes for
        // the status itself, both ways. The selection is "the put whose value
        // comes from the status": the rows' key (tasks) is a DIFFERENT block,
        // and the rows' field names are their own category.
        Set<String> fields = new TreeSet<>();
        String body = methodBody(codeOf(CLI), "emitTau3(Parsed args, PrintStream out)");
        Matcher puts = Pattern.compile("payload\\.put\\(\"([^\"]+)\",[^;]*status\\.")
                .matcher(body);
        while (puts.find()) fields.add(puts.group(1));

        assertThat(fields)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the CLI must still write the "
                        + "tiering's status under its own keys")
                .isNotEmpty();

        assertThat(declared("eval_tiering_status_fields"))
                .as("★ A FIELD NAME IS A CONTRACT ★ the downstream reads the status off "
                        + "the wire; a key the CLI stopped writing is a key a quoted "
                        + "document would keep describing")
                .isEqualTo(new ArrayList<>(fields));

        // ③ the current status -- the one the recorded provenance implies
        boolean neverRecorded = Pattern.compile("ROLLOUT_RUN_ID\\s*=\\s*null")
                .matcher(codeOf(TAU3)).find();
        List<String> current = declared("eval_tiering_current_status");

        assertThat(current)
                .as("★ THE CURRENT STATUS IS ONE VALUE ★ a list of possible statuses "
                        + "would say nothing about which one is in force")
                .hasSize(1);

        assertThat(states)
                .as("★ THE CURRENT STATUS MUST BE A STATE THE ENUM DECLARES ★ a status "
                        + "the enum does not have is a spelling nobody can read")
                .containsKey(current.get(0));

        if (neverRecorded) {
            assertThat(current.get(0))
                    .as("★ UNATTESTED IS STRONGER THAN STALE ★ the rollout run id was "
                            + "never recorded, so the tiering's status is UNATTESTED "
                            + "whatever the clock says -- and the manifest has to say so")
                    .isEqualTo("UNATTESTED");
        } else {
            assertThat(current.get(0))
                    .as("★ THE MEASUREMENT WAS RECORDED ★ the provenance carries a run "
                            + "id, so the tiering can no longer read UNATTESTED -- the "
                            + "manifest's value has to move with it")
                    .isNotEqualTo("UNATTESTED");
        }
    }

    /**
     * R448: THE TIERING'S DECLARED CONSTANTS, AND WHICH OF THEM ARE EMPTY.
     *
     * <p>★ WHY A SECOND IDENTIFIER SPACE ★ {@code eval_tiering_fields} holds
     * the tiering's WIRE field names -- the record components' camelCase
     * accessors ({@code rolloutRunId}, {@code measuredAt}).  The six
     * constants the class DECLARES are a different set of spellings
     * ({@code ROLLOUT_RUN_ID}, {@code MEASURED_AT}), and a downstream
     * document may quote either one -- so the manifest has to carry both.</p>
     *
     * <p>★ AND WHICH SLOTS ARE EMPTY ★ the manifest already publishes the
     * status the recorded provenance IMPLIES ({@code UNATTESTED}), and that
     * is DERIVED from the rollout run id being null.  But the two empty
     * slots are the actual open gap (B15: the measurement's identity was
     * never recorded), and a document that wants to say WHY has to read the
     * slots themselves.  ⇒ the empty set is DERIVED here, not asserted.</p>
     *
     * <p>★ THE PEER'S CLAIM WAS PARTLY ALREADY TRUE ★ R441 registered the
     * three states and the derived current status; what was missing was
     * this block.  A letter is a claim about a version of the code, not
     * about the code.</p>
     */
    @Test
    void theTieringConstantsArePublishedAndTheEmptySlotsAreDerived() {
        // ① the six declared constants -- name and initializer, both ways
        Map<String, String> constants = new TreeMap<>();
        Matcher m = Pattern.compile(
                "public\\s+static\\s+final\\s+[\\w.<>\\[\\]]+\\s+([A-Z_][A-Z_0-9]*)\\s*=\\s*([^;]+);")
                .matcher(codeOf(TAU3));
        while (m.find()) constants.put(m.group(1), m.group(2).trim());

        assertThat(constants)
                .as("★ THE GATE MUST SEE SOMETHING ★ if the class's shape changed, this "
                        + "comparison would be vacuously true")
                .isNotEmpty();

        assertThat(declared("eval_tiering_constants"))
                .as("★ A CONSTANT NAME IS A CONTRACT ★ a downstream document may spell "
                        + "'ROLLOUT_RUN_ID' or 'DATASET' verbatim; a constant the class "
                        + "declares and the manifest does not name is a name nobody was "
                        + "told about, and a name the manifest lists and the class does "
                        + "not declare is a promise the code does not keep")
                .isEqualTo(new ArrayList<>(constants.keySet()));

        // ② which slots are EMPTY -- derived from the source, both ways
        Set<String> empty = new TreeSet<>();
        for (Map.Entry<String, String> e : constants.entrySet()) {
            if ("null".equals(e.getValue())) empty.add(e.getKey());
        }

        assertThat(declared("eval_tiering_empty_slots"))
                .as("★ WHICH SLOTS ARE EMPTY IS PART OF THE CONTRACT ★ the current status "
                        + "says what the empty slots IMPLY; the slots themselves say WHY")
                .isEqualTo(new ArrayList<>(empty));
    }

    // ------------------------------------------------------------------
    // the curated categories: every declared symbol still exists
    // ------------------------------------------------------------------

    @Test
    void everyDeclaredApiSymbolStillExists() {
        JsonNode api = manifest().path("categories").path("eval_api");
        List<String> missing = new ArrayList<>();

        for (JsonNode entry : api) {
            String symbol = entry.path("symbol").asText();
            String source = entry.path("source").asText();
            int hash = symbol.indexOf('#');
            String className = hash < 0 ? symbol : symbol.substring(0, hash);
            String member = hash < 0 ? "" : symbol.substring(hash + 1);
            String simple = className.substring(className.lastIndexOf('.') + 1);

            String code = codeOf(source);
            if (!code.contains(simple) || !code.contains(member)) {
                missing.add(symbol + " (" + source + ")");
            }
        }

        assertThat(missing)
                .as("★ A DECLARED SYMBOL THAT NO LONGER EXISTS IS A PROMISE THE CODE "
                        + "DOES NOT KEEP ★ the downstream would keep quoting it")
                .isEmpty();
    }

    @Test
    void everyDeclaredModuleEntryPointStillExists() {
        JsonNode modules = manifest().path("categories").path("eval_modules");
        List<String> missing = new ArrayList<>();

        for (JsonNode entry : modules) {
            String pom = read(repoRoot().resolve(entry.path("source").asText()));
            if (!pom.contains("<artifactId>" + entry.path("artifactId").asText() + "</artifactId>")) {
                missing.add(entry.path("artifactId").asText() + " (artifactId)");
            }
            String mainClass = entry.path("mainClass").asText();
            if (!mainClass.isEmpty() && !pom.contains(mainClass)) {
                missing.add(entry.path("artifactId").asText() + " (mainClass " + mainClass + ")");
            }
            for (JsonNode plugin : entry.path("plugins")) {
                if (!pom.contains("<artifactId>" + plugin.asText() + "</artifactId>")) {
                    missing.add(entry.path("artifactId").asText() + " (plugin " + plugin.asText() + ")");
                }
            }
        }

        assertThat(missing)
                .as("the entry point of a module is what 'java -jar' needs")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // the diff a downstream reads has to stay readable
    // ------------------------------------------------------------------

    @Test
    void theListsAreSortedSoTheDiffStaysReadable() {
        for (String name : List.of("eval_rpc_methods", "eval_cli_commands",
                "eval_cli_options", "eval_rpc_aliases", "eval_tool_names",
                "eval_run_meta_keys", "eval_check_kinds", "eval_error_prefixes",
                "eval_tiering_fields", "intent_profile_names", "intent_kind_names",
                "eval_tiering_status_fields", "eval_tiering_current_status",
                "eval_tiering_constants", "eval_tiering_empty_slots",
                "rpc_method_names", "rpc_method_names_not_served",
                "metrics_snapshot_keys", "metrics_fidelity_probe_keys",
                "metrics_memory_fidelity_keys")) {
            List<String> declared = declared(name);
            List<String> sorted = new ArrayList<>(declared);
            java.util.Collections.sort(sorted);
            assertThat(declared)
                    .as("★ THE LIST MUST BE SORTED ★ an unsorted list reshuffles on every "
                            + "commit, and the downstream has to read that diff to learn "
                            + "what moved")
                    .isEqualTo(sorted);
        }
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    private static Path repoRoot() {
        return RepoRoot.find(MANIFEST);
    }

    private static JsonNode manifest() {
        try {
            Path file = repoRoot().resolve(MANIFEST);
            return new ObjectMapper().readTree(read(file));
        } catch (Exception e) {
            throw new AssertionError("the manifest must be readable JSON: " + e, e);
        }
    }

    private static List<String> declared(String category) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : manifest().path("categories").path(category)) {
            out.add(n.asText());
        }
        return out;
    }

    /** the file's code with comments dropped and literal contents KEPT. */
    private static String codeOf(String relativePath) {
        return JavaSourceScanner.codeWithLiterals(read(repoRoot().resolve(relativePath)));
    }

    // ------------------------------------------------------------------
    // R420m: the extraction helpers the three new categories share
    // ------------------------------------------------------------------

    /**
     * A MAP-shaped category: the field names are the keys and the values are
     * the text. (A list-shaped category is read by {@link #declared(String)} —
     * reading a map with it would silently yield the VALUES.)
     */
    private static Map<String, String> declaredMap(String category) {
        Map<String, String> out = new TreeMap<>();
        manifest().path("categories").path(category)
                .fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue().asText()));
        return out;
    }

    /**
     * The body of one enum declaration — so a gate can read the enum's
     * constants without also matching a same-shaped constant somewhere
     * else in the file.
     */
    private static String enumBody(String code, String declaration) {
        int at = code.indexOf(declaration);
        assertThat(at)
                .as("★ THE GATE MUST FIND ITS INPUT ★ the enum '%s' is not in the file",
                        declaration)
                .isGreaterThan(-1);
        int open = code.indexOf('{', at);
        return code.substring(open, matchingBrace(code, open) + 1);
    }

    /** every production .java file under {@code aethercode/}. */
    private static List<Path> mainJavaSources() {
        Path root = repoRoot().resolve("aethercode");
        List<Path> out = new ArrayList<>();
        try {
            for (Path p : JavaSourceScanner.javaFiles(root)) {
                String s = p.toString().replace('\\', '/');
                if (s.contains("/src/main/java/")) out.add(p);
            }
        } catch (Exception e) {
            throw new AssertionError("must walk the production sources: " + e, e);
        }
        return out;
    }

    /**
     * Every {@code dispatcher.register(name, …)} in production code, mapped to
     * the class that declares it. The name may be a literal or a
     * {@code String} constant, so the constants of the declaring file are
     * resolved first — a constant reference is how most of the namespaced
     * surfaces are written ({@code dispatcher.register(METHOD_GET, …)}).
     */
    private static Map<String, Set<String>> declaredDispatcherNames() {
        Map<String, Set<String>> out = new TreeMap<>();
        Pattern p = Pattern.compile("dispatcher\\.register\\(\\s*([A-Za-z_\"][^,)]*?)\\s*,");
        for (Path file : mainJavaSources()) {
            String code = JavaSourceScanner.codeWithLiterals(read(file));
            Map<String, String> constants = stringConstants(code);
            Matcher m = p.matcher(code);
            while (m.find()) {
                String arg = m.group(1).trim();
                String name = arg.startsWith("\"")
                        ? arg.substring(1, arg.length() - 1)
                        : constants.get(arg);
                if (name != null) {
                    out.computeIfAbsent(name, k -> new TreeSet<>())
                            .add(classNameOf(file));
                }
            }
        }
        return out;
    }

    /** the {@code String NAME = "value"} constants of one file. */
    private static Map<String, String> stringConstants(String code) {
        Map<String, String> out = new TreeMap<>();
        Matcher m = Pattern.compile("\\bString\\s+([A-Z][A-Z0-9_]*)\\s*=\\s*\"([^\"]*)\"")
                .matcher(code);
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    /** the method names the HTTP transport's switch answers to. */
    private static Set<String> httpCaseLabels() {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("case\\s+\"([^\"]+)\"\\s*->").matcher(codeOf(HTTP_SERVER));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /**
     * The simple names of every class production code constructs. ★ WHY THIS
     * IS THE "IS IT WIRED" SIGNAL ★ a class that production code never
     * instantiates cannot have registered anything on the dispatcher, so
     * the names it declares are dead on EVERY transport. The fully
     * qualified {@code new org.aethercode…EnsembleRpc(…)} counts too, which
     * is why the qualified prefix is matched and only the last segment kept.
     */
    private static Set<String> instantiatedClassNames() {
        Set<String> out = new TreeSet<>();
        Pattern p = Pattern.compile("new\\s+((?:[A-Za-z_][A-Za-z0-9_]*\\.)*)([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");
        for (Path file : mainJavaSources()) {
            Matcher m = p.matcher(JavaSourceScanner.codeWithLiterals(read(file)));
            while (m.find()) out.add(m.group(2));
        }
        return out;
    }

    /** the class a production source file declares — its file stem. */
    private static String classNameOf(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".java") ? name.substring(0, name.length() - 5) : name;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("must be readable: " + file + " (" + e + ")", e);
        }
    }

    private static List<String> quoted(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"").matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static int matchingParen(String code, int openIndex) {
        int depth = 0;
        for (int i = openIndex; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return code.length();
    }

    /**
     * R420k: the body of one method, found by its signature — so a gate can
     * look at what ONE method writes without scanning the whole file (the
     * CLI writes rows in several places and only some of them are the
     * tiering's).
     */
    private static String methodBody(String code, String signature) {
        int at = code.indexOf(signature);
        if (at < 0) {
            return "";
        }
        int open = code.indexOf('{', at);
        if (open < 0) {
            return "";
        }
        return code.substring(open, matchingBrace(code, open) + 1);
    }

    private static int matchingBrace(String code, int openIndex) {
        int depth = 0;
        for (int i = openIndex; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return code.length();
    }

    /**
     * R420k: the components of a record declaration, as {type, name} pairs.
     *
     * <p>Read out of the DECLARATION, not out of a hand-written list: the
     * point of the gate is that the wire names are the record's own
     * component names, so the two cannot drift — which only means something
     * if the record is the source of truth for the names.</p>
     */
    private static List<String[]> recordComponents(String code, String recordName) {
        List<String[]> out = new ArrayList<>();
        int at = code.indexOf("record " + recordName + "(");
        if (at < 0) {
            return out;
        }
        int open = code.indexOf('(', at);
        int close = matchingParen(code, open);
        for (String part : topLevelArgs(code.substring(open + 1, close))) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            Matcher m = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*$").matcher(p);
            if (!m.find()) {
                continue;
            }
            out.add(new String[] {p.substring(0, m.start(1)).trim(), m.group(1)});
        }
        return out;
    }

    /**
     * R420j: the arguments of one call, split at the TOP-LEVEL commas only —
     * a comma inside a nested call or a list literal is not an argument
     * boundary.
     */
    private static List<String> topLevelArgs(String args) {
        List<String> parts = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            if (c == ',' && depth == 0) {
                parts.add(buf.toString().trim());
                buf.setLength(0);
            } else {
                buf.append(c);
            }
        }
        parts.add(buf.toString().trim());
        return parts;
    }
}
