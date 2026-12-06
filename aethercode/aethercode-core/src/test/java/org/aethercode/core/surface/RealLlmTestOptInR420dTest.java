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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.surface;

import org.aethercode.core.support.JavaSourceScanner;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420d: THE PROVIDER MUST BE REACHABLE ONLY THROUGH THE GATE.
 *
 * <p>★ THE PROBLEM THIS KEEPS OUT ★ the evaluation module has three
 * tests that can call a real model. On 2026-12-06 the provider
 * answered {@code 429} and the whole reactor went red for a reason
 * that had nothing to do with the code. The fix was a gate — but a
 * gate that every test has to <b>remember</b> is a gate that some
 * test will eventually forget, and a forgotten gate is invisible:
 * the test still passes on a machine that happens to have a
 * credential, and it fails on the provider's mood.
 *
 * <p>★ WHY A SOURCE-LEVEL GATE ★ the gate's rules are about the
 * SHAPE of the module's tests (one door, every door user asks first,
 * no engine inherits the default provider), and the shape cannot be
 * observed from the outside — a test that reaches the provider looks
 * exactly like one that does not, until the provider answers. So the
 * rules are checked where they are written: in the source.
 *
 * <p>★ WHAT IS PINNED ★
 * <ul>
 *   <li>there is exactly ONE gate — the file that decides
 *       {@code optIn};</li>
 *   <li>the opt-in property and the credential are each spelled
 *       <b>once</b>, and both are spelled IN the gate (two spellings
 *       is two rules, and one of them drifts);</li>
 *   <li>the provider client has <b>one door</b> — the tests do not
 *       build their own;</li>
 *   <li>every door user asks the gate first;</li>
 *   <li>a model call goes through the door (or through the
 *       deterministic mock);</li>
 *   <li>an engine in this module never inherits the default
 *       provider — the default options read the credential out of
 *       the environment, so an engine that does not say what it wants
 *       binds "whatever this machine happens to have", and that is a
 *       door the gate cannot see;</li>
 *   <li>and the scan is not vacuous: the tree is found, the gate is
 *       found, and every marker still matches at least one file.</li>
 * </ul>
 *
 * <p>★ WHAT IT DOES NOT ANSWER ★ it says nothing about whether a
 * model call is appropriate, only about whether it was asked for.
 * And it cannot see a call that leaves the module by another route
 * (a raw HTTP client, a shell command). The gate covers the paths
 * this module has; it is not a sandbox.
 */
class RealLlmTestOptInR420dTest {

    /** the evaluation module's test tree — the only place that may reach a provider. */
    private static final String EVALS_TESTS =
            "aethercode/aethercode-evals/src/test/java/org/aethercode/evals";

    /** the opt-in property — spelled once, in the gate. */
    private static final String PROPERTY = "aethercode.evals.realLlm";

    /** the credential — spelled once, in the gate. */
    private static final String ENV = "MINIMAX_API_KEY";

    // ------------------------------------------------------------------
    // the gate itself
    // ------------------------------------------------------------------

    @Test
    void theGateIsFoundAndItIsTheOnlyOne() {
        Path gate = gate();
        assertThat(gate)
                .as("★ THE GATE MUST BE A REAL FILE ★ the file that decides 'may this test "
                        + "reach the provider' has to exist")
                .exists();
        assertThat(codeOf(gate))
                .as("★ THE GATE OWNS THE RULE ★ the file that declares %s must also declare "
                        + "the credential it needs — otherwise the property and the credential "
                        + "live apart from each other", PROPERTY)
                .contains(ENV);
    }

    // ------------------------------------------------------------------
    // one spelling of each rule
    // ------------------------------------------------------------------

    @Test
    void theOptInPropertyIsSpelledExactlyOnceAndInTheGate() {
        int total = 0;
        List<Path> carriers = new ArrayList<>();
        for (Path file : testFiles()) {
            int n = occurrences(codeOf(file), PROPERTY);
            if (n > 0) {
                carriers.add(file);
                total += n;
            }
        }

        assertThat(total)
                .as("★ THE PROPERTY MUST BE SPELLED EXACTLY ONCE ★ found %d — a second "
                        + "spelling is a second rule, and one of the two will drift", total)
                .isEqualTo(1);
        assertThat(carriers)
                .as("★ THE PROPERTY BELONGS TO THE GATE ★ the file that spells it is the "
                        + "file that reads it")
                .containsExactly(gate());
    }

    @Test
    void theCredentialIsSpelledExactlyOnceAndInTheGate() {
        int total = 0;
        List<Path> carriers = new ArrayList<>();
        for (Path file : testFiles()) {
            int n = occurrences(codeOf(file), ENV);
            if (n > 0) {
                carriers.add(file);
                total += n;
            }
        }

        assertThat(total)
                .as("★ THE CREDENTIAL MUST BE SPELLED EXACTLY ONCE ★ found %d — the env var "
                        + "name is part of the contract with the operator, and two spellings "
                        + "means one of them checks the wrong variable", total)
                .isEqualTo(1);
        assertThat(carriers)
                .as("★ THE CREDENTIAL BELONGS TO THE GATE ★ the file that spells it is the "
                        + "file that reads it")
                .containsExactly(gate());
    }

    // ------------------------------------------------------------------
    // one door to the provider
    // ------------------------------------------------------------------

    @Test
    void theProviderClientHasExactlyOneDoor() {
        List<Path> doors = filesMatching(code -> code.contains("new SpringAiChatClient("));

        assertThat(doors)
                .as("★ THE PROVIDER CLIENT MUST HAVE ONE DOOR ★ the tests must not build "
                        + "their own client — a gate can only see the doors it knows about, "
                        + "and a second door is a test that reaches the provider by default")
                .containsExactly(gate());
    }

    @Test
    void everyDoorUserAsksTheGateFirst() {
        String name = gateName();
        List<Path> users = filesMatching(code -> code.contains(name + ".client(")
                || code.contains(name + ".options("));

        assertThat(users)
                .as("★ THE DOOR MUST HAVE USERS ★ if nobody takes the client or the options "
                        + "from the gate, the gate is not gating anything")
                .isNotEmpty();

        List<Path> unchecked = new ArrayList<>();
        for (Path file : users) {
            if (!codeOf(file).contains(name + ".optIn(")) unchecked.add(file);
        }

        assertThat(unchecked)
                .as("★ A DOOR USER THAT DOES NOT ASK THE GATE IS A TEST THAT REACHES THE "
                        + "PROVIDER BY DEFAULT ★ every file that takes the client or the "
                        + "provider options from the gate must ask the gate first")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // the ways to reach the model without the door
    // ------------------------------------------------------------------

    @Test
    void aModelCallGoesThroughTheDoor() {
        List<Path> callers = filesMatching(code -> matches(code, "\\.query\\s*\\("));

        assertThat(callers)
                .as("★ THE SCAN MUST SEE THE MODEL CALLS ★ a rule that matches nothing is a "
                        + "rule that proves nothing")
                .isNotEmpty();

        String name = gateName();
        List<Path> bypass = new ArrayList<>();
        for (Path file : callers) {
            String code = codeOf(file);
            boolean throughDoor = code.contains(name + ".client(")
                    || code.contains(name + ".options(")
                    || code.contains("MockChatClient");
            if (!throughDoor) bypass.add(file);
        }

        assertThat(bypass)
                .as("★ A MODEL CALL MUST GO THROUGH THE DOOR ★ a test that queries an engine "
                        + "without taking the client from the gate reaches whatever the engine "
                        + "bound by itself")
                .isEmpty();
    }

    @Test
    void anEngineInThisModuleNeverInheritsTheDefaultProvider() {
        List<Path> engines = filesMatching(code -> code.contains("AetherCodeEngine.builder()"));

        assertThat(engines)
                .as("★ THE SCAN MUST SEE THE ENGINES ★ the engine is the other way into a "
                        + "provider, and it is the way the gate cannot see")
                .isNotEmpty();

        List<Path> inheriting = new ArrayList<>();
        for (Path file : engines) {
            if (!codeOf(file).contains(".options(")) inheriting.add(file);
        }

        assertThat(inheriting)
                .as("★ AN ENGINE THAT DOES NOT DECLARE ITS OPTIONS INHERITS THE DEFAULT "
                        + "PROVIDER ★ the default options read the credential out of the "
                        + "environment, so the engine binds whatever this machine happens to "
                        + "have — and the gate has no way to see it")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // the gate must not be able to pass by looking at nothing
    // ------------------------------------------------------------------

    @Test
    void theGateIsNotVacuous() {
        assertThat(testFiles().size())
                .as("★ THE TREE MUST NOT BE EMPTY ★ a gate that scans no files passes every "
                        + "rule it has")
                .isGreaterThanOrEqualTo(5);

        String name = gateName();
        assertThat(filesMatching(code -> code.contains(name + ".client(")).size())
                .as("★ THE CLIENT DOOR MUST BE IN USE ★ if no test takes the client from the "
                        + "gate, the client rule is dead weight")
                .isGreaterThanOrEqualTo(1);
        assertThat(filesMatching(code -> code.contains(name + ".options(")).size())
                .as("★ THE OPTIONS DOOR MUST BE IN USE ★ if no engine takes the options from "
                        + "the gate, the options rule is dead weight")
                .isGreaterThanOrEqualTo(1);
        assertThat(filesMatching(code -> matches(code, "\\.query\\s*\\(")).size())
                .as("★ THE MODEL-CALL MARKER MUST STILL MATCH ★ a marker that matches nothing "
                        + "is a rule that proves nothing")
                .isGreaterThanOrEqualTo(1);
        assertThat(filesMatching(code -> code.contains("AetherCodeEngine.builder()")).size())
                .as("★ THE ENGINE MARKER MUST STILL MATCH ★ a marker that matches nothing is "
                        + "a rule that proves nothing")
                .isGreaterThanOrEqualTo(1);
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    /** the file that decides whether a test may reach the provider. */
    private static Path gate() {
        List<Path> gates = filesMatching(code -> matches(code, "\\bboolean\\s+optIn\\s*\\("));
        assertThat(gates)
                .as("★ THE GATE MUST BE FOUND, AND IT MUST BE ONE ★ the file that decides "
                        + "'may this test reach the provider' has to exist and has to be "
                        + "unique — two of them is two rules that drift")
                .hasSize(1);
        return gates.get(0);
    }

    /** the gate's simple class name, so the rules do not hard-code it. */
    private static String gateName() {
        String fileName = gate().getFileName().toString();
        return fileName.endsWith(".java") ? fileName.substring(0, fileName.length() - 5) : fileName;
    }

    private static List<Path> testFiles() {
        List<Path> files;
        try {
            files = JavaSourceScanner.javaFiles(repoRoot().resolve(EVALS_TESTS));
        } catch (Exception e) {
            throw new AssertionError("must be walkable: " + EVALS_TESTS + " (" + e + ")", e);
        }
        assertThat(files)
                .as("★ THE SCAN MUST FIND THE TREE ★ %s has to exist — a gate that scans "
                        + "nothing passes every rule it has", EVALS_TESTS)
                .isNotEmpty();
        return files;
    }

    private static List<Path> filesMatching(Predicate<String> predicate) {
        List<Path> out = new ArrayList<>();
        for (Path file : testFiles()) {
            if (predicate.test(codeOf(file))) out.add(file);
        }
        return out;
    }

    /** the file's code with comments dropped and literal contents KEPT. */
    private static String codeOf(Path file) {
        return JavaSourceScanner.codeWithLiterals(read(file));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("must be readable: " + file + " (" + e + ")", e);
        }
    }

    private static boolean matches(String code, String regex) {
        return Pattern.compile(regex).matcher(code).find();
    }

    private static int occurrences(String haystack, String needle) {
        int n = 0;
        int i = haystack.indexOf(needle);
        while (i >= 0) {
            n++;
            i = haystack.indexOf(needle, i + needle.length());
        }
        return n;
    }

    private static Path repoRoot() {
        return RepoRoot.find("public-surface.json");
    }
}
