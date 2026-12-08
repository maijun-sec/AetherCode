package org.aethercode.core.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420s-A1 — the credential-name rule, in one place.
 *
 * <h2>★ WHY THE HISTORICAL RULES ARE RE-IMPLEMENTED HERE ★</h2>
 * <p>The point of this test is not "the rule is what I wrote a minute ago".
 * It is that <b>the new rule is a superset of EVERY historical rule</b>:
 * the bash path's substring rule, the hook path's suffix rule, and the
 * talon's case-sensitive substring rule. If it were not, one of the paths
 * would again keep a variable another path strips — which is the defect
 * this round removes.
 *
 * <p>★ R463: "A SUPERSET", NOT "THE UNION" ★ the rule is the union of the
 * three marker sets <b>plus</b> the hook path's own bare-{@code KEY} rule,
 * applied on every path ⇒ ⇒ it is <b>strictly stricter</b> than that union,
 * and two groups of names are stripped because of it: names that merely
 * contain a marker with no word boundary (the hook path used to keep
 * those), and bare-{@code KEY} names at a word boundary (the shell path
 * used to keep those).  The last test below pins that difference as
 * deliberate — without it, "narrow the rule back to exactly the union"
 * would look like a harmless cleanup.
 *
 * <p>⇒ the two historical rules are re-implemented here as REFERENCE
 * implementations (copied from the code as it was), and the property is
 * asserted over a table of names. If a future change loosens the rule, this
 * test is what says so.
 */
class CredentialNamesR420sTest {

    /** ★ HISTORY: the bash tool's rule, before R420s-A1 (substring match). */
    private static boolean oldBashRule(String name) {
        if (name == null) return false;
        String n = name.toUpperCase(Locale.ROOT);
        return n.contains("API_KEY") || n.contains("APIKEY")
                || n.contains("TOKEN") || n.contains("SECRET")
                || n.contains("PASSWORD") || n.contains("PASSWD")
                || n.contains("CREDENTIAL") || n.contains("PRIVATE_KEY");
    }

    /** ★ HISTORY: the hook environment's rule, before R420s-A1 (suffix + boundary). */
    private static boolean oldHookRule(String name) {
        if (name == null) return false;
        String upper = name.toUpperCase(Locale.ROOT);
        for (String suffix : List.of("API_KEY", "APIKEY", "KEY", "TOKEN", "SECRET", "PASSWORD", "CREDENTIAL")) {
            if (upper.endsWith(suffix)) {
                int suffixStart = upper.length() - suffix.length();
                if (suffixStart == 0) return true;
                char prev = upper.charAt(suffixStart - 1);
                if (prev == '_' || Character.isDigit(prev)) return true;
            }
        }
        return false;
    }

    /** ★ HISTORY: the talon backend's rule, before R420s-A1 (substring, case-SENSITIVE). */
    private static boolean oldTalonRule(String name) {
        if (name == null) return false;
        for (String marker : List.of("APIKEY", "API_KEY", "AUTHORIZATION", "BEARER",
                "CREDENTIAL", "OAUTH", "PASSWORD", "SECRET", "TOKEN")) {
            if (name.contains(marker)) return true;   // ★ case-SENSITIVE ★
        }
        return false;
    }

    /** ★ THE TABLE ★ names both paths have an opinion about. */
    private static final List<String> NAMES = List.of(
            "MINIMAX_API_KEY", "DEEPSEEK_API_KEY", "GITHUB_TOKEN", "DB_PASSWORD",
            "AWS_SECRET_ACCESS_KEY", "MYTOKEN", "SSH_PRIVATE_KEY", "ANTHROPIC_APIKEY",
            "OPENAI_API_KEY", "PASSWD", "SOME_CREDENTIAL", "TOKEN_VALUE",
            "HTTP_AUTHORIZATION", "MY_BEARER_TOKEN", "OAUTH_CLIENT_SECRET",
            "SSH_KEY", "KEY", "KEYRING", "MONKEY", "TOKENIZERS_PARALLELISM",
            "PATH", "TEMP", "JAVA_HOME", "AETHERCODE_ALLOW_ANY_PATH", "HOME", "USER");

    @Test
    @DisplayName("R420s-A1: the new rule catches everything EVERY historical rule caught")
    void theNewRuleIsASupersetOfEveryHistoricalRule() {
        for (String name : NAMES) {
            boolean now = CredentialNames.isCredentialName(name);
            if (oldBashRule(name)) {
                assertTrue(now, "the bash path used to strip " + name + " — the shell must not start seeing it");
            }
            if (oldHookRule(name)) {
                assertTrue(now, "the hook path used to strip " + name + " — the hook subprocess must not start seeing it");
            }
            if (oldTalonRule(name)) {
                assertTrue(now, "the talon backend used to strip " + name + " — the backend must not start seeing it");
            }
        }
    }

    @Test
    @DisplayName("R420s-A1: the two historical rules really did disagree")
    void theTwoHistoricalRulesReallyDidDisagree() {
        // ★ THIS TEST IS THE POINT OF THE WHOLE ROUND ★ if the two rules
        // had always agreed, there would have been nothing to fix. It pins
        // the DEFECT, so that a later reader can see what the single rule
        // is protecting against.
        //
        // ★ THE LEAKING SHAPES ARE THE SUFFIX WITHOUT A SEPARATOR ★
        // "MYTOKEN" / "MYAPIKEY" / "MYSECRET": the shell's substring rule
        // caught them, the hook's suffix rule did not (it wants a word
        // boundary) ⇒ the hook subprocess saw them.
        // ★ AND NOTE what is NOT a leak: "SSH_PRIVATE_KEY" — the hook rule
        // had a bare "KEY" suffix rule, so it caught that one too. (I had
        // written it down as a leak; this test is what corrected it.)
        assertTrue(oldBashRule("MYTOKEN"), "the bash rule caught MYTOKEN");
        assertFalse(oldHookRule("MYTOKEN"), "★ the hook rule did NOT ⇒ the hook subprocess saw it");
        assertTrue(oldBashRule("MYAPIKEY"), "the bash rule caught MYAPIKEY");
        assertFalse(oldHookRule("MYAPIKEY"), "★ the hook rule did NOT ⇒ the hook subprocess saw it");
        assertTrue(oldBashRule("MYSECRET"), "the bash rule caught MYSECRET");
        assertFalse(oldHookRule("MYSECRET"), "★ the hook rule did NOT ⇒ the hook subprocess saw it");
        // ★ the one that is NOT a divergence:
        assertTrue(oldHookRule("SSH_PRIVATE_KEY"), "the hook rule caught SSH_PRIVATE_KEY (bare KEY suffix)");
        assertTrue(oldBashRule("SSH_PRIVATE_KEY"), "the bash rule caught it too");
    }

    @Test
    @DisplayName("R420s-A1: the talon backend's rule was case-SENSITIVE and knew three more markers")
    void theTalonRuleWasCaseSensitiveAndKnewThreeMoreMarkers() {
        // ★ THE SECOND DIVERGENCE, IN THE OTHER DIRECTION ★ the shell's rule
        // had no AUTHORIZATION / BEARER / OAUTH marker ⇒ an
        // HTTP_AUTHORIZATION reached the shell child while the talon backend
        // scrubbed it.
        assertTrue(oldTalonRule("HTTP_AUTHORIZATION"), "the talon rule caught HTTP_AUTHORIZATION");
        assertFalse(oldBashRule("HTTP_AUTHORIZATION"), "★ the shell rule did NOT ⇒ the shell child inherited it");
        assertFalse(oldHookRule("HTTP_AUTHORIZATION"), "★ the hook rule did NOT either");
        // ★ and it was case-sensitive ⇒ a lower-case name slipped past it:
        assertFalse(oldTalonRule("my_api_key"), "★ the talon rule was case-sensitive ⇒ it missed it");
        assertTrue(oldBashRule("my_api_key"), "the shell rule uppercased first ⇒ it caught it");
    }

    @Test
    @DisplayName("R463: the rule is STRICTLY stricter than the union — the bare KEY rule, applied everywhere")
    void theRuleIsStrictlyStricterThanTheUnionOfTheMarkers() {
        // ★ THE MARKER UNION, SPELLED OUT ★ these eleven markers are the
        // union of the three historical marker sets -- and nothing more.
        List<String> union = List.of("API_KEY", "APIKEY", "PRIVATE_KEY", "PASSWD",
                "PASSWORD", "CREDENTIAL", "SECRET", "TOKEN", "AUTHORIZATION",
                "BEARER", "OAUTH");
        for (String marker : union) {
            assertTrue(CredentialNames.isCredentialName(marker),
                    marker + " is in the union, so the rule must catch it");
        }

        // ★ THE DIFFERENCE, PINNED ★ the union misses a bare-KEY name; the
        //   rule catches it.  If this ever stops holding, the rule has been
        //   narrowed back to exactly the union -- and then the shell and the
        //   hook path can disagree again, which is the whole defect.
        assertFalse(oldBashRule("SSH_KEY"),
                "★ the bash rule did NOT catch SSH_KEY ⇒ the union misses it");
        assertTrue(CredentialNames.isCredentialName("SSH_KEY"),
                "★ the one rule catches SSH_KEY on every path");

        // ★ AND THE OTHER SIDE OF THE SAME DIFFERENCE ★ the hook path used
        //   to KEEP a name that merely contains a marker with no word
        //   boundary; the one rule strips it.
        assertFalse(oldHookRule("TOKENIZERS_PARALLELISM"),
                "★ the hook rule kept it (it wanted a word boundary)");
        assertTrue(CredentialNames.isCredentialName("TOKENIZERS_PARALLELISM"),
                "★ the one rule strips it on every path");

        // ★ AND THE BOUNDARY IS STILL THERE ★ the bare-KEY rule is a
        //   word-boundary rule, not a substring rule: MONKEY and KEYRING
        //   are ordinary variables.
        assertFalse(CredentialNames.isCredentialName("MONKEY"));
        assertFalse(CredentialNames.isCredentialName("KEYRING"));
    }

    @Test
    @DisplayName("R420s-A1: credential-shaped names are recognised")
    void credentialShapedNamesAreRecognised() {
        for (String name : List.of("MINIMAX_API_KEY", "GITHUB_TOKEN", "DB_PASSWORD",
                "AWS_SECRET_ACCESS_KEY", "MYTOKEN", "SSH_PRIVATE_KEY", "SSH_KEY", "KEY",
                "HTTP_AUTHORIZATION", "MY_BEARER_TOKEN", "OAUTH_CLIENT_SECRET")) {
            assertTrue(CredentialNames.isCredentialName(name), name + " should be credential-shaped");
        }
    }

    @Test
    @DisplayName("R420s-A1: ordinary names are left alone")
    void ordinaryNamesAreLeftAlone() {
        for (String name : List.of("PATH", "TEMP", "JAVA_HOME", "HOME", "USER",
                "AETHERCODE_ALLOW_ANY_PATH", "MONKEY", "KEYRING")) {
            assertFalse(CredentialNames.isCredentialName(name), name + " should NOT be credential-shaped");
        }
    }

    @Test
    @DisplayName("R420s-A1: null and empty are not credential-shaped")
    void nullAndEmptyAreNotCredentialShaped() {
        assertFalse(CredentialNames.isCredentialName(null));
        assertFalse(CredentialNames.isCredentialName(""));
    }

    @Test
    @DisplayName("R420s-A1: sanitize keeps the order and drops the credential names")
    void sanitizeKeepsOrderAndDropsCredentialNames() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("PATH", "C:\\bin");
        env.put("MYTOKEN", "leaked-by-the-hook-path-before");
        env.put("TEMP", "C:\\Temp");
        env.put("SSH_PRIVATE_KEY", "leaked-too");

        Map<String, String> out = CredentialNames.sanitize(env);

        assertEquals(List.of("PATH", "TEMP"), List.copyOf(out.keySet()));
        assertEquals("C:\\bin", out.get("PATH"));
        assertEquals("C:\\Temp", out.get("TEMP"));
    }
}
