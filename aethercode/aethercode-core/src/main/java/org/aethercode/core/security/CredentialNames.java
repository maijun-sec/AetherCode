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

package org.aethercode.core.security;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ★ R420s-A1: ONE CREDENTIAL-NAME RULE, STATED ONCE ★
 *
 * <p>★ WHY THIS CLASS EXISTS ★ there used to be <b>THREE</b> rules for "does
 * this environment variable name look like a secret", and they disagreed:
 *
 * <ul>
 *   <li>the <b>bash tool</b> ({@code BashTool.isCredentialName}) matched by
 *       <b>substring</b>: {@code API_KEY / APIKEY / TOKEN / SECRET / PASSWORD
 *       / PASSWD / CREDENTIAL / PRIVATE_KEY} anywhere in the name;</li>
 *   <li>the <b>hook environment</b> ({@code hooks.Env.isSecretEnv}) matched by
 *       <b>suffix + word boundary</b>: {@code API_KEY / APIKEY / KEY / TOKEN
 *       / SECRET / PASSWORD / CREDENTIAL};</li>
 *   <li>the <b>talon backend</b> ({@code RuntimeEnv.isScrubbedBackendEnvKey})
 *       matched by <b>substring, case-SENSITIVE</b>, and knew three markers
 *       the shell's rule did not: {@code AUTHORIZATION / BEARER / OAUTH}.</li>
 * </ul>
 *
 * <p>⇒ the same variable could have <b>two different fates</b> on two paths
 * that both exist in the product:
 * <ul>
 *   <li>{@code MYTOKEN}, {@code MYAPIKEY}, {@code MYSECRET} — bash
 *       <b>stripped</b> them (substring), the hook path <b>kept</b> them
 *       (it wanted a word boundary) ⇒ the hook subprocess saw a credential
 *       the shell would not have seen;</li>
 *   <li>{@code HTTP_AUTHORIZATION} — the <b>shell</b> did <b>not</b> strip it
 *       (its marker list had no {@code AUTHORIZATION}) while the talon
 *       backend did ⇒ the shell child inherited an authorization header;</li>
 *   <li>{@code TOKENIZERS_PARALLELISM} — bash stripped it (substring
 *       {@code TOKEN}), the hook path kept it ⇒ a false positive on one path
 *       and not on the other.</li>
 * </ul>
 *
 * <p>★ THE RULE HERE IS A <b>SUPERSET OF EVERY HISTORICAL RULE</b> ★ so
 * that <b>no path keeps what another path strips</b>. Being stricter is
 * the safe direction: a rule that is looser than one of them is a leak.
 *
 * <p>★ AND "SUPERSET" IS NOT THE SAME WORD AS "UNION" ★ the rule has two
 * parts, and the second one is why: {@link #MARKERS} <b>is</b> the union of
 * the three historical marker sets, and {@code BARE_KEY} is the hook path's
 * own bare-{@code KEY} rule — which that union does <b>not</b> contain
 * (neither the shell's nor the talon's marker list ever had a bare
 * {@code KEY}). The rule applies <b>both</b> parts on <b>every</b> path
 * ⇒ ⇒ <b>the rule is strictly stricter than the union</b>, and that
 * difference is deliberate (it is what stops the shell from keeping a name
 * the hook path strips).
 *
 * <p>★ THE PRICE, NAMED ★ two groups of names are newly stripped, and a
 * reader deserves to know which:
 * <ul>
 *   <li><b>on the hook path</b>: a name that merely <i>contains</i> a marker
 *       with no word boundary — {@code TOKENIZERS_PARALLELISM} — used to be
 *       <b>kept</b> there (the hook rule wanted a boundary) and is now
 *       stripped;</li>
 *   <li><b>on the shell path</b>: a bare-{@code KEY} name at a word boundary
 *       — {@code SSH_KEY}, {@code GPG_KEY}, {@code HOST_KEY} — used to be
 *       <b>kept</b> there (the shell's marker list had no bare
 *       {@code KEY}) and is now stripped.</li>
 * </ul>
 * ⇒ ⇒ both are false positives <b>on purpose</b>: the alternative is the
 * shape this class exists to kill — one path keeping what another path
 * strips.
 *
 * <p>★ AND ONE MORE THING THE UNION FIXES ★ the talon's rule was
 * <b>case-sensitive</b> ({@code key.contains(marker)}), so a lower-case
 * {@code my_api_key} slipped past it while the shell caught it ⇒ the one
 * rule is case-insensitive.
 *
 * <p>★ THE RULE IS BY NAME, NEVER BY VALUE ★ deciding that a name looks like
 * a secret must not require looking at the secret — otherwise the check
 * itself becomes the thing that leaks.
 *
 * <p>★ WHY core ★ every caller lives in a module that depends on core
 * ({@code aethercode-tools} for the shell, {@code aethercode-talon} for the
 * backend, {@code aethercode-code} for the hooks) ⇒ core is the one place
 * all of them can reach. Putting it anywhere else would have made one of
 * them depend on the others.
 */
public final class CredentialNames {

    /**
     * ★ THE MARKERS ★ a name is credential-shaped when it contains one of
     * these. They are the union of the THREE historical rule sets, minus the
     * bare {@code KEY} (which needs a word boundary — see
     * {@link #isCredentialName}).
     *
     * <p>★ AND THE RULE IS NOT ONLY THESE ★ the rule is <b>these markers
     * PLUS the bare-{@code KEY} rule below</b>, applied on every path ⇒ ⇒
     * <b>the rule is strictly stricter than this union</b> — see the class
     * javadoc for the two groups of names that are stripped because of it.
     */
    public static final List<String> MARKERS = List.of(
            "API_KEY",
            "APIKEY",
            "PRIVATE_KEY",
            "PASSWD",
            "PASSWORD",
            "CREDENTIAL",
            "SECRET",
            "TOKEN",
            // ★ FROM THE TALON'S BACKEND RULE ★ the shell's rule never
            // caught these three ⇒ an `HTTP_AUTHORIZATION` reached the
            // shell child while the talon backend scrubbed it.
            "AUTHORIZATION",
            "BEARER",
            "OAUTH");

    /**
     * The bare {@code KEY} marker only counts at a word boundary, so
     * {@code MONKEY} and {@code KEYRING} stay ordinary variables while
     * {@code SSH_KEY} and {@code KEY} do not.
     *
     * <p>★ IT IS THE HOOK PATH'S OWN RULE, AND THE ONE RULE APPLIES IT
     * EVERYWHERE ★ it is <b>not</b> part of the marker union (the shell's
     * and the talon's marker lists never had a bare {@code KEY}) ⇒ ⇒ the
     * shell therefore strips {@code SSH_KEY} now, where it used to keep it
     * ⇒ ⇒ that is a false positive, on purpose.
     */
    private static final String BARE_KEY = "KEY";

    private CredentialNames() {}

    /**
     * ★ THE ONE ANSWER ★ is this environment-variable name credential-shaped?
     *
     * @param name the variable name (case-insensitive); {@code null} is not
     * @return {@code true} when the name looks like it carries a secret
     */
    public static boolean isCredentialName(String name) {
        if (name == null || name.isEmpty()) return false;
        String n = name.toUpperCase(Locale.ROOT);
        for (String marker : MARKERS) {
            if (n.contains(marker)) return true;
        }
        if (n.endsWith(BARE_KEY)) {
            int start = n.length() - BARE_KEY.length();
            if (start == 0) return true;
            char prev = n.charAt(start - 1);
            if (prev == '_' || Character.isDigit(prev)) return true;
        }
        return false;
    }

    /**
     * The environment minus the credential-shaped names.
     *
     * @param source the environment to filter
     * @return a new map holding every non-credential entry, in the source's
     *         order
     */
    public static Map<String, String> sanitize(Map<String, String> source) {
        Map<String, String> out = new LinkedHashMap<>();
        if (source == null) return out;
        for (Map.Entry<String, String> e : source.entrySet()) {
            if (!isCredentialName(e.getKey())) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }
}
