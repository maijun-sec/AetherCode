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

package org.aethercode.code.hooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Sanitized subprocess environments for Hooks v2 command handlers.
 *
 * <p>Java-native port of the Python
 * {@code deepagents_code.hooks.env} module. The sanitizer keeps the
 * process environment but strips values whose names look like
 * secrets.</p>
 *
 * <p>★ R420s-A1: THE RULE IS NOT WRITTEN HERE ★ this class used to carry
 * its own marker list — a <b>second</b> copy of the rule the bash tool
 * also had, and the two disagreed: the bash rule matched by substring, this
 * one by suffix + word boundary. So the same variable had two fates
 * ({@code MYTOKEN}, {@code MYAPIKEY} and {@code MYSECRET} were stripped for
 * the shell and kept for the hook subprocess). ⇒ both paths now ask
 * {@link org.aethercode.core.security.CredentialNames}, which holds the one
 * rule (a <b>superset of every historical rule</b> — the union of their
 * markers, plus the hook path's own bare-{@code KEY} rule, applied on every
 * path — so no path keeps what another path strips).</p>
 */
public final class Env {

    /**
     * Shared bound for legacy hook subprocesses and the migration
     * adapter's nested {@code subprocess.run}. Keep the legacy
     * dispatcher and the Hooks v2 migration aligned.
     */
    public static final double HOOK_SUBPROCESS_TIMEOUT = 5.0;

    private Env() {}

    /**
     * Build an inherited environment safe to pass to hook subprocesses.
     *
     * <p>Strips values whose names look like secrets. Hooks are
     * user-authored trusted code, but secret values should not be
     * ambiently available.</p>
     *
     * @param source environment to sanitize; defaults to the process env
     * @return a new environment mapping suitable for
     *         {@code ProcessBuilder.environment()}
     */
    public static Map<String, String> sanitizeHookEnviron(Map<String, String> source) {
        Map<String, String> env = source == null ? System.getenv() : source;
        return org.aethercode.core.security.CredentialNames.sanitize(env);
    }

    /**
     * Return whether the given environment variable name looks like a
     * secret.
     *
     * <p>★ R420s-A1: DELEGATE, DO NOT RESTATE ★ the markers live in
     * {@code CredentialNames}; a second copy of a rule is a second rule that
     * can disagree — and this one did.</p>
     */
    public static boolean isSecretEnv(String name) {
        return org.aethercode.core.security.CredentialNames.isCredentialName(name);
    }
}
