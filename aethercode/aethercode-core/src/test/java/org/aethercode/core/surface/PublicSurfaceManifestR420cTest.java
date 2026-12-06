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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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
 *   <li>the metrics snapshot keys are exactly the public constants;</li>
 *   <li>every declared API symbol still exists;</li>
 *   <li>every declared module entry point still exists;</li>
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
                "eval_api", "eval_modules")) {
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
    void theCliCommandsAreExactlyTheOnesTheCliDispatches() {
        Set<String> fromSource = new TreeSet<>();
        Matcher m = Pattern.compile("case\\s+\"([^\"]+)\"\\s*->\\s*(?:cmd|emit)[A-Za-z]*\\s*\\(")
                .matcher(codeOf(CLI));
        while (m.find()) fromSource.add(m.group(1));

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

    @Test
    void theMetricsSnapshotKeysAreExactlyThePublicConstants() {
        Map<String, String> fromSource = new TreeMap<>();
        Matcher m = Pattern.compile(
                "public\\s+static\\s+final\\s+String\\s+([A-Z_]+)\\s*=\\s*\"([^\"]*)\"\\s*;")
                .matcher(codeOf(METRICS));
        while (m.find()) fromSource.put(m.group(2), "MetricsCollector." + m.group(1));

        Map<String, String> declared = new TreeMap<>();
        manifest().path("categories").path("metrics_snapshot_keys")
                .fields().forEachRemaining(e ->
                        declared.put(e.getKey(), e.getValue().asText()));

        assertThat(declared)
                .as("★ A SNAPSHOT KEY IS A WIRE NAME ★ the value is what a client reads; "
                        + "the symbol is where it comes from — the downstream quotes the "
                        + "value and needs to know the symbol moved")
                .isEqualTo(fromSource);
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
        for (String name : List.of("eval_rpc_methods", "eval_cli_commands", "eval_cli_options")) {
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
}
