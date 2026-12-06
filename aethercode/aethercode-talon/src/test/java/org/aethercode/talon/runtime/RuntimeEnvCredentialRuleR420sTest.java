package org.aethercode.talon.runtime;

import org.aethercode.core.security.CredentialNames;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420s-A1 — the talon backend asks the SAME credential rule the shell asks.
 *
 * <p>★ WHY THIS FILE EXISTS ★ the talon backend carried a THIRD copy of the
 * credential-name rule (substring, and <b>case-sensitive</b>), and it knew
 * three markers the shell's rule did not: {@code AUTHORIZATION},
 * {@code BEARER}, {@code OAUTH}. ⇒ an {@code HTTP_AUTHORIZATION} reached the
 * shell child while the talon backend scrubbed it, and a lower-case
 * {@code my_api_key} slipped past the talon while the shell caught it.
 *
 * <p>⇒ one rule now, in core's {@code CredentialNames}.
 */
class RuntimeEnvCredentialRuleR420sTest {

    @Test
    @DisplayName("R420s-A1: the secret half is the ONE rule")
    void theSecretHalfIsTheOneRule() {
        for (String name : List.of("HTTP_AUTHORIZATION", "MYTOKEN", "GITHUB_TOKEN",
                "MINIMAX_API_KEY", "AWS_SECRET_ACCESS_KEY", "MY_BEARER_TOKEN",
                "OAUTH_CLIENT_SECRET", "PATH", "HOME", "LANG")) {
            assertEquals(CredentialNames.isCredentialName(name),
                    RuntimeEnv.isScrubbedBackendEnvKey(name),
                    "the backend must ask the one rule about " + name);
        }
    }

    @Test
    @DisplayName("R420s-A1: the case-sensitivity is gone")
    void theCaseSensitivityIsGone() {
        // ★ THE OLD RULE WAS `key.contains(marker)` — case-SENSITIVE ★
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("my_api_key"),
                "a lower-case credential name must be scrubbed too");
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("My_Token"));
    }

    @Test
    @DisplayName("R420s-A1: the hijack keys and the tracing prefixes stay")
    void theHijackKeysAndTheTracingPrefixesStay() {
        // ★ THESE ARE NOT CREDENTIAL NAMES ★ they are "a child process can
        // load code through this variable" and "this provider's telemetry
        // key" — a different concern, so they stay where they are.
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("LD_PRELOAD"));
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("BASH_ENV"));
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("LANGSMITH_API_KEY"));
        assertTrue(RuntimeEnv.isScrubbedBackendEnvKey("LANGCHAIN_API_KEY"));
        assertFalse(RuntimeEnv.isScrubbedBackendEnvKey("HOME"));
    }

    @Test
    @DisplayName("R420s-A1: the public marker constant is DERIVED from the one rule")
    void thePublicMarkerConstantIsDerived() {
        assertArrayEquals(CredentialNames.MARKERS.toArray(new String[0]),
                RuntimeEnv.BACKEND_ENV_SECRET_MARKERS,
                "the constant stays (it is part of this module's ported surface) but the "
                        + "list must not be written down twice");
    }

    @Test
    @DisplayName("R420s-A1: the backend environment really drops the credential-shaped names")
    void theBackendEnvironmentReallyDropsTheCredentialShapedNames() {
        // ★ NOT VACUOUS ★ the allow-list admits anything starting with
        // "LC_", so "LC_SECRET" passes the allow-list and is dropped by the
        // scrub ⇒ the filter is live, not a no-op behind a narrower list.
        Map<String, String> env = new LinkedHashMap<>();
        env.put("LC_ALL", "en_US.UTF-8");
        env.put("LC_SECRET", "s3cret");
        env.put("HOME", "/home/u");

        Map<String, String> out = RuntimeEnv.backendChildEnv(env);

        assertTrue(out.containsKey("LC_ALL"));
        assertTrue(out.containsKey("HOME"));
        assertFalse(out.containsKey("LC_SECRET"),
                "a credential-shaped name must not reach the backend child");
    }
}
