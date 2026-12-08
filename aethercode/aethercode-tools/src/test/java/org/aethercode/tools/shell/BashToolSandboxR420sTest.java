package org.aethercode.tools.shell;

import org.aethercode.core.app.AppState;
import org.aethercode.core.security.CredentialNames;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420s — the sandbox boundaries that were stated but not enforced.
 *
 * <p>Three things this round, all in the shell:
 * <ol>
 *   <li><b>A1</b> the credential rule is not written here any more (it lives
 *       in {@code CredentialNames});</li>
 *   <li><b>B1</b> the deny list runs on the permission module's engine
 *       ({@code CommandAllowlist}) instead of a second loop;</li>
 *   <li><b>C1</b> the captured output has a hard cap.</li>
 * </ol>
 */
class BashToolSandboxR420sTest {

    private static Map<String, Object> input(String command) {
        Map<String, Object> in = new HashMap<>();
        in.put("command", command);
        return in;
    }

    private static Tool.CallContext ctxIn(Path cwd) {
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        ctx.setExtra("app_state", new AppState("s1", cwd));
        return ctx;
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name");
        return os != null && os.toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    // -------------------------------------------------------------- A1

    @Test
    @DisplayName("R420s-A1: the shell asks the ONE rule, it does not restate it")
    void theShellAsksTheOneRule() {
        for (String name : List.of("MINIMAX_API_KEY", "GITHUB_TOKEN", "MYTOKEN",
                "SSH_PRIVATE_KEY", "PATH", "TEMP", "MONKEY")) {
            assertEquals(CredentialNames.isCredentialName(name), BashTool.isCredentialName(name),
                    "the shell's answer must be the one rule's answer for " + name);
        }
    }

    @Test
    @DisplayName("R420s-A1: a name the hook path used to leak is gone from the shell too")
    void aNameTheHookPathUsedToLeakIsGone() {
        Map<String, String> env = new HashMap<>();
        env.put("PATH", "C:\\bin");
        env.put("MYTOKEN", "x");
        env.put("MYSECRET", "y");

        Map<String, String> out = BashTool.sanitizedEnv(env);

        assertFalse(out.containsKey("MYTOKEN"));
        assertFalse(out.containsKey("MYSECRET"));
        assertTrue(out.containsKey("PATH"));
    }

    @Test
    @DisplayName("R420s-A1: the shell now catches the markers the talon backend knew")
    void theShellNowCatchesTheMarkersTheTalonBackendKnew() {
        // ★ THE OTHER DIVERGENCE ★ the talon's rule knew AUTHORIZATION /
        // BEARER / OAUTH and the shell's did not ⇒ an HTTP_AUTHORIZATION
        // reached the shell child. The one rule carries them over.
        Map<String, String> env = new HashMap<>();
        env.put("PATH", "C:\\bin");
        env.put("HTTP_AUTHORIZATION", "Bearer x");
        env.put("MY_BEARER_TOKEN", "y");

        Map<String, String> out = BashTool.sanitizedEnv(env);

        assertFalse(out.containsKey("HTTP_AUTHORIZATION"));
        assertFalse(out.containsKey("MY_BEARER_TOKEN"));
        assertTrue(out.containsKey("PATH"));
    }

    // -------------------------------------------------------------- B1

    @Test
    @DisplayName("R420s-B1: the deny list IS the permission module's engine")
    void theDenyListIsThePermissionEngine() {
        org.aethercode.permission.CommandAllowlist list = BashTool.buildDenylist();

        // the table really is in the engine ...
        assertTrue(list.size() > 0, "the deny list must not be empty");
        // ... and the engine really decides:
        assertFalse(list.check("rm -rf /").allowed());
        assertTrue(list.check("ls -la").allowed());
    }

    @Test
    @DisplayName("R420s-B1: a refusal still names the pattern AND the reason")
    void aRefusalStillNamesThePatternAndTheReason() {
        BashTool.DenyReason dr = BashTool.checkDenylist("rm -rf /");
        assertNotNull(dr);
        assertNotNull(dr.pattern());
        assertNotNull(dr.reason());
        assertTrue(dr.reason().contains("root filesystem"), dr.reason());
        // ★ THE PATTERN IS THE RULE'S PATTERN, not a re-spelling of it
        assertTrue(dr.pattern().contains("rm"), dr.pattern());
    }

    @Test
    @DisplayName("R463: the deny table is built ONCE — the process environment cannot change under it")
    void theDenyTableIsBuiltOnce() {
        // ★ WHY THIS IS A CONTRACT, NOT AN OPTIMISATION ★ the table reads
        // AETHERCODE_BASH_DENYLIST from the process environment, and the
        // process environment is fixed when the JVM starts ⇒ ⇒ rebuilding
        // the table per command re-read the same string and re-created every
        // rule for nothing ⇒ ⇒ and the footgun the peer session's 38th
        // letter worried about ("somebody will cache this and an env-var
        // change will stop taking effect") cannot happen, because there is
        // no env-var change to take effect.
        assertSame(BashTool.buildDenylist(), BashTool.buildDenylist(),
                "the deny table must be built once, not per command");
        // ★ AND THE DECISIONS ARE UNCHANGED ★ the cached table still
        //   refuses what the built-in set refuses.
        assertNotNull(BashTool.checkDenylist("rm -rf /"));
        assertNull(BashTool.checkDenylist("ls -la"));
    }

    @Test
    @DisplayName("R420s-B1: ordinary commands are still allowed")
    void ordinaryCommandsAreStillAllowed() {
        assertNull(BashTool.checkDenylist("ls -la"));
        assertNull(BashTool.checkDenylist("git status"));
        assertNull(BashTool.checkDenylist("mvn -q -B test"));
    }

    // -------------------------------------------------------------- C1

    @Test
    @DisplayName("R420s-C1: the captured output is capped, and the cap says so")
    void theCapturedOutputIsCapped(@TempDir Path root) {
        // ★ A COMMAND THAT PRINTS FAR MORE THAN THE CAP ★
        // 4000 lines x ~40 characters ≈ 160 000 characters, above the
        // 100 000 cap.
        String command = isWindows()
                ? "for /L %i in (1,1,4000) do @echo AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
                : "for i in $(seq 1 4000); do echo AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA; done";

        Tool.ToolResult r = BashTool.call(input(command), ctxIn(root));
        String out = r.output() == null ? "" : r.output().toString();

        assertFalse(r.isError(), "the command itself must succeed: " + out);
        assertTrue(out.contains("output truncated"),
                "★ a truncated result must SAY it was truncated — otherwise the model reads it as complete");
        assertTrue(out.length() <= BashTool.MAX_CAPTURED_OUTPUT_CHARS + 500,
                "the captured output must stay near the cap, got " + out.length() + " characters");
    }

    @Test
    @DisplayName("R420s-C1: a small output is NOT truncated")
    void aSmallOutputIsNotTruncated(@TempDir Path root) {
        Tool.ToolResult r = BashTool.call(input("echo hello-from-the-cap-test"), ctxIn(root));
        String out = r.output() == null ? "" : r.output().toString();

        assertFalse(out.contains("output truncated"), "a small output must not be truncated");
        assertTrue(out.contains("hello-from-the-cap-test"), out);
    }

    @Test
    @DisplayName("R420s-C1: the tool description quotes the cap from the constant")
    void theDescriptionQuotesTheCapFromTheConstant() {
        String description = BashTool.build().description();
        assertTrue(description.contains(String.valueOf(BashTool.MAX_CAPTURED_OUTPUT_CHARS)),
                "the description must tell the model the cap: " + description);
    }
}
