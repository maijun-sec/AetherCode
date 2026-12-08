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

package org.aethercode.cli;

import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.stream.ClaudeStreamJsonEmitter;
import org.aethercode.core.stream.StreamConsumerGuard;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.engine.springai.SpringAiChatClient;
import org.aethercode.mcp.McpManager;
import org.aethercode.mcp.McpServers;
import org.aethercode.permission.SettingsPermissions;
import org.aethercode.permission.cli.GrantsCli;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.tasks.cli.TaskCli;
import org.aethercode.tools.StandardTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * CLI entry point. Mirrors the TS {@code entrypoints/cli.tsx} — fast-path dispatch followed
 * by a full REPL bootstrap.
 *
 * <p>Fast paths:
 * <ul>
 *   <li>{@code --version} -&gt; print version and exit</li>
 *   <li>{@code --print "..."} -&gt; non-interactive single turn (headless SDK mode)</li>
 *   <li>{@code --help} / no args -&gt; REPL</li>
 * </ul>
 */
@Command(
        name = "aethercode",
        mixinStandardHelpOptions = true,
        version = "aethercode 0.3.0",
        description = "Java AI agent — local-first, MCP-friendly, ready for the JVM.",
        subcommands = { McpCommand.class, TuiCommand.class, TaskCli.class, GrantsCli.class,
                        SessionCommand.class, WorkflowCommand.class,
                        // aethercode a2a <host> card | send | stream | get | cancel
                        A2aCommand.class }
)
public class Main implements Callable<Integer> {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);

    // ANSI dim/reset codes. The tui-jline module used to expose
    // a {@code TerminalPalette} with the same constants; after the module
    // was retired we inline the two codes we still need (DIM and RESET)
    // to keep the --print tool-use / SideNote lines formatted. Anything
    // fancier (256-color, truecolor) should live in the TUI bundle, not
    // in this headless path.
    private static final String ANSI_DIM = "\u001b[2m";
    private static final String ANSI_RESET = "\u001b[0m";

    @Parameters(arity = "0..1", description = "Optional prompt for non-interactive mode (with --print).")
    String prompt;

    @Option(names = {"--provider"}, description = "Provider name (e.g. minmax, glm, qwen, deepseek, anthropic, openai, gemini). Default: first provider in ~/.aethercode/providers.yaml, or 'minmax' if the file is missing.")
    String providerName;

    @Option(names = {"--model"}, description = "Model id. Default: provider's defaultModel in providers.yaml, AETHERCODE_DEFAULT_MODEL env var, or 'MiniMax-M3' for the legacy single-provider path.")
    String model;

    @Option(names = {"--print", "-p"}, description = "Run a single turn non-interactively and exit.")
    boolean printMode;

    @Option(names = {"--permission-mode"}, converter = LenientPermissionModeConverter.class, description = "Permission mode: ${COMPLETION-CANDIDATES}. Accepts the scheduler's camelCase spelling too (R747). Default: ${DEFAULT-VALUE} (overridden to BYPASS_PERMISSIONS in --print mode since there is no interactive prompt).")
    PermissionMode permissionMode = PermissionMode.DEFAULT;

    @Option(names = {"--cwd"}, description = "Working directory. Default: current dir.")
    Path cwd = Path.of("").toAbsolutePath();

    @Option(names = {"--api-key"}, description = "API key for the chosen provider (or set the provider-specific env var).")
    String apiKey;

    @Option(names = {"--base-url"}, description = "Override MiniMax's base URL (advanced).")
    String baseUrl;

    @Option(names = {"--verbose", "-v"}, description = "Verbose logging (DEBUG level for the LLM client).")
    boolean verbose;

    // ---- R747: scheduler-compatibility options -------------------------
    // External dispatchers (Multica and anything else that already speaks
    // the Claude Code stream-json protocol) drive AetherCode as a
    // subprocess. They inject a fixed argv regardless of what the tool
    // actually needs, and their docs state that protocol-critical flags
    // are dropped from user-supplied arguments because overriding them
    // would break the daemon's connection. The practical consequence for
    // us is simple: every flag such a scheduler sends must at least parse,
    // or the process dies before it can answer.
    //
    // None of these change local behaviour. They exist so the same binary
    // can be registered as a custom runtime profile.

    @Option(names = {"--output-format"}, description = "Output format for --print: text (default) or stream-json (Claude Code NDJSON protocol, R747).")
    String outputFormat = "text";

    @Option(names = {"--input-format"}, description = "Accepted for protocol compatibility; AetherCode reads the prompt as a single JSONL user frame (R747).")
    String inputFormat = "text";

    // --mcp-config is NOT redeclared here: Main already owns that option at
    // line ~183 ("Path to mcp.json. Default: .aethercode/mcp.json in cwd").
    // A duplicate @Option name is a runtime-only picocli failure
    // (DuplicateOptionAnnotationsException), invisible to javac — it took a
    // real --print run to surface. The existing field already accepts an
    // absolute path, which is exactly the shape a scheduler passes.

    @Option(names = {"--settings"}, description = "Accepted for protocol compatibility; AetherCode does not read Claude-style settings files and ignores this (R747).")
    Path claudeSettingsPath;

    @Option(names = {"--disallowed-tools"}, split = ",", description = "Tool names to disable for this run (R747).")
    List<String> disallowedTools = new ArrayList<>();

    @Option(names = {"--effort"}, description = "Reasoning effort hint from the scheduler; recorded but not yet mapped to a provider parameter (R747).")
    String effort;

    @Option(names = {"--strict-mcp-config"}, description = "Accepted for protocol compatibility (R747).")
    boolean strictMcpConfig;

    @Option(names = {"--resume"}, description = "Resume a prior session id from the scheduler (R747).")
    String resumeSessionId;

    @Option(names = {"--max-tokens"}, description = "Max tokens in the model's response (default 4096; provider default if 0).")
    int maxTokens = 4096;

    /** per-session context window in tokens. Default 0 (AutoCompact's 200K).
     *  Set to 1_000_000 for million-token models. */
    @Option(names = {"--context-window"}, description = "Context window in tokens (default 0 = AutoCompact's 200K; 1_000_000 for million-token models).")
    int contextWindow = 0;

    @Option(names = {"--max-turns"}, description = "Hard cap on model turns per query (default 0 = UNBOUNDED). When it is set, the engine tells the model to wrap up in the last fifth of the budget and ends the turn with stopReason=max_iterations if the cap is reached. The loop detectors (--loop-detect-*) and the stall detector stop pathological repetition regardless of this cap. Env: AETHERCODE_MAX_TURNS.")
    int maxTurns = 0;

    /** ★ R417: the per-turn WALL-CLOCK budget, in seconds.
     *
     * <p>★ WHY A SECOND BUDGET ★ a turn COUNT cannot bound a turn whose
     * calls are all different, and R416's live matrix measured exactly
     * that: two scenarios whose work was DONE and whose turn kept running
     * anyway (104 and 142 model calls). ⇒ the missing bound is time. */
    @Option(names = {"--max-turn-seconds"}, description = "Hard cap on the wall-clock seconds one turn may run (default 600 = ten minutes; 0 = UNBOUNDED). The engine tells the model to wrap up in the last fifth of the budget and ends the turn with stopReason=max_duration if the budget is reached. This is the bound for a turn whose calls are all DIFFERENT, which --max-turns cannot catch. Env: AETHERCODE_MAX_TURN_SECONDS.")
    int maxTurnSeconds = -1;

    // ★ R464: THE --help TEXT CARRIES NO HISTORY ★ these option
    // descriptions used to open with "Prior round:" — a development marker
    // that means nothing to the user reading --help ⇒ ⇒ the history lives in
    // THIS comment, not in the string. Pinned by
    // scripts/check-description-truth.py.
    @Option(names = {"--loop-detect-window"}, description = "Sliding-window size for the loop detector (default 8). Set to 0 to disable. The same tool call must appear --loop-detect-threshold times in this many turns to trigger a stop.")
    int loopDetectWindow = 8;

    @Option(names = {"--loop-detect-threshold"}, description = "Number of identical tool calls in the window that triggers a stop (default 3). Must be <= window.")
    int loopDetectThreshold = 3;

    /** R80a: threshold for the high-risk tool pattern. Default 4 (it
     *  was 2 before R80a). The old default of 2 fired whenever any high-risk
     *  tool was called twice in 8 turns, regardless of input. R80a bumped
     *  it to 4 + full-fingerprint matching so legitimate exploration
     *  (e.g. `ls` then `cat`) is no longer killed as a "loop". */
    @Option(names = {"--loop-detect-high-risk-threshold"}, description = "Number of identical high-risk tool calls (same tool name + same input) that triggers a stop (default 4). Set to 0 to disable the high-risk pattern.")
    int loopDetectHighRiskThreshold = 4;

    @Option(names = {"--no-color"}, description = "Disable ANSI colours in the TUI.")
    boolean noColor;

    /**
     * R343: explicit single-file providers.yaml override. When
     * set, the daemon reads THIS file instead of the
     * install-dir + cwd cascade — useful for ops scripts
     * ("launch the daemon with a custom catalogue for the
     * duration of this CI run") and for testing new
     * catalogues without modifying the install. The
     * {@code AETHERCODE_PROVIDERS_YAML} env var has the
     * same effect; CLI flag wins when both are set.
     *
     * <p>When this flag is unset AND the env var is unset,
     * the daemon uses the R343 cascade (install-dir yaml →
     * cwd yaml → bundled yaml → bundledDefaults()).
     */
    @Option(names = {"--providers-yaml"}, description = "Explicit path to a single providers.yaml file. Overrides the install-dir + cwd cascade. Same as AETHERCODE_PROVIDERS_YAML env var (flag wins).")
    Path providersYamlOverride;

    /**
     * R343: explicit install directory. Defaults to the
     * directory holding the daemon jar (resolved via the
     * jar's protection domain). Overriding this is mainly
     * useful for dev / test contexts where the daemon is
     * launched from a build / target dir and the operator
     * wants to point at a separate "installed as if" tree.
     */
    @Option(names = {"--install-dir"}, description = "Install directory whose providers.yaml is the global catalogue. Default: parent dir of the daemon jar.")
    Path installDirOverride;

    @Option(names = {"--mcp-config"}, description = "Path to mcp.json. Default: .aethercode/mcp.json in cwd.")
    Path mcpConfig;

    /** R6: multi-session transcript directory. Where the daemon keeps one
     *  transcript file per session, so a second client -- or a restart --
     *  can pick the session back up. */
    @Option(names = {"--sessions-dir"}, description = "Multi-session transcript directory. Default: .aethercode/sessions in cwd.")
    Path sessionsDir;

    /** R388: the git repo new worktrees are attached
     *  to. When set, {@code createSession({worktree:
     *  "..."})} creates a REAL {@code git worktree}
     *  (branch {@code aethercode/<name>}) instead of an
     *  empty directory. When unset, the daemon falls
     *  back to {@code AETHERCODE_WORKTREE_SOURCE_REPO}
     *  and then to the plain-directory mode (which the
     *  worktreeStatus RPC reports as
     *  {@code available: false}).
     *
     *  <p>Pre-R388 there was no way to configure this on
     *  the daemon at all: the setter existed but nothing
     *  outside a test called it, so the daemon always
     *  ran in plain-directory mode while the RPCs
     *  looked like they were doing git isolation. */
    @Option(names = {"--worktree-source-repo"},
            description = "Git repo that new worktrees attach to. Enables real `git worktree` isolation. "
                    + "Falls back to AETHERCODE_WORKTREE_SOURCE_REPO, then to plain-directory mode.")
    String worktreeSourceRepo;

    /** disable skill discovery. By default the engine
     *  scans {@code ~/.aethercode/skills/} and {@code <cwd>/.aethercode/skills/}
     *  for SKILL.md files; pass this flag to skip the scan
     *  (e.g. in unit tests or to keep startup fast). */
    @Option(names = {"--no-skills"}, description = "Disable SKILL.md discovery.")
    boolean noSkills = false;

    /** disable agent discovery. By default the engine
     *  scans {@code ~/.aethercode/agents/} for {@code <name>/agent.md};
     *  pass this flag to skip the scan. */
    @Option(names = {"--no-agents"}, description = "Disable Mavis agent discovery.")
    boolean noAgents = false;

    /**
     * R173: disable the AetherCodeAgent create-agent
     * system-prompt fragment. The fragment adds explicit
     * "call todo_write first", "batch related tool calls",
     * and "do not stop after the first tool call" rules
     * on top of the existing {@code SystemPrompt}. By
     * default the daemon enables it; a user who wants the
     * legacy prompt can pass {@code --no-create-agent} or
     * set {@code AETHERCODE_CREATE_AGENT=false}.
     */
    @Option(names = {"--no-create-agent"},
            description = "Disable the AetherCodeAgent create-agent system-prompt fragment.")
    boolean noCreateAgent = false;

    /** opt-out helper. Reads the CLI flag and the
     *  env var, defaulting to {@code true} (enabled) when
     *  neither is set. The env-var spelling matches the
     *  flag: {@code AETHERCODE_CREATE_AGENT=false} disables. */
    boolean createAgentEnabled() {
        if (System.getenv("AETHERCODE_CREATE_AGENT") != null) {
            String v = System.getenv("AETHERCODE_CREATE_AGENT").trim().toLowerCase();
            if (v.equals("false") || v.equals("0") || v.equals("no") || v.equals("off")) {
                return false;
            }
        }
        return !noCreateAgent;
    }

    /** R29: headless daemon mode. The process reads JSON-RPC 2.0
     *  messages from stdin and writes them to stdout. Tools (TUI,
     *  multica, custom orchestrators) spawn this process and
     *  pipe requests through it. Mutually exclusive with the
     *  REPL. */
    @Option(names = {"--daemon"}, description = "Run as a headless JSON-RPC daemon. Reads requests from stdin, writes responses / notifications to stdout. Logging goes to stderr.")
    boolean daemon;

    /** HTTP listener port. When > 0 (and {@link #daemon} is set),
     *  the daemon also exposes its JSON-RPC interface over HTTP/WebSocket
     *  in addition to stdio. {@code 0} = stdio only (default). */
    @Option(names = {"--daemon-port"}, description = "If > 0, expose the JSON-RPC interface over HTTP on the given port. Works alongside --daemon stdio.")
    int daemonPort = 0;

    /** R80: HTTP+WebSocket listener port. When > 0, the daemon runs
     *  in HTTP mode (no stdio) and accepts multiple WebSocket clients
     *  at ws://localhost:N/ws. Set to 0 to disable (default).
     *
     *  <p>HTTP mode is the recommended way to run the daemon for
     *  desktop-app frontends (Tauri, Electron, native, …) because
     *  each client gets its own connection and the engine state is
     *  shared across all of them. */
    @Option(names = {"--http-port"}, description = "If > 0, run the daemon in HTTP+WebSocket mode on the given port. The JSON-RPC 2.0 surface is exposed at ws://localhost:N/ws. Multiple clients share the same engine. Mutually exclusive with --daemon.")
    int httpPort = 0;

    public static void main(String[] args) {
        // removed the JavawAutoRelaunch path. It was only
        // meaningful for the JLine/Lanterna fullscreen REPL (which
        // needed `javaw` on Windows to attach a console). The Ink
        // TUI runs in its own Node process and has no such constraint.
        // Quiet SLF4J bootstrap — logback-classic on the classpath will be configured by the
        // first log statement; no programmatic setup required for R1.
        CommandLine cl = new CommandLine(new Main());
        // the `tui` subcommand forwards unknown args to the
        // Ink TUI. Allow unmatched arguments on the `tui` subcommand
        // and treat unknown options (`--print`, `--no-color`, etc.)
        // as positional args so they reach the Ink process.
        picocli.CommandLine.Model.ParserSpec tuiParser = cl.getSubcommands().get("tui").getCommandSpec().parser();
        tuiParser.unmatchedArgumentsAllowed(true);
        tuiParser.unmatchedOptionsArePositionalParams(true);
        int code = cl.execute(args);
        System.exit(code);
    }

    @Override
    public Integer call() throws Exception {
        // Fast path: --version / --help handled by picocli mixins.

        if (printMode) {
            // R747: a scheduler driving us over the Claude Code stream-json
            // protocol sends the prompt on stdin (as one JSONL user frame),
            // not as an argv positional. Accept both; argv wins when present
            // so a human running --print by hand is unaffected.
            String effectivePrompt = prompt;
            boolean streamJson = "stream-json".equalsIgnoreCase(outputFormat);
            if (effectivePrompt == null || effectivePrompt.isBlank()) {
                effectivePrompt = readPromptFromStdin(streamJson);
            }
            if (effectivePrompt == null || effectivePrompt.isBlank()) {
                System.err.println("--print requires a prompt argument (or a prompt on stdin)");
                return 2;
            }
            // --print is non-interactive. The default permission mode would
            // block on a permission prompt (e.g. for file_write) that nobody
            // can answer in a headless context. Bump to BYPASS_PERMISSIONS by
            // default so file_write / file_edit / bash just work. The user
            // can still override with --permission-mode if they want prompts.
            if (permissionMode == PermissionMode.DEFAULT) {
                permissionMode = PermissionMode.BYPASS_PERMISSIONS;
            }
            return streamJson ? runStreamJson(effectivePrompt) : runHeadless(effectivePrompt);
        }
        // positional argument without --print is almost always a mistake.
        if (prompt != null && !prompt.isBlank()) {
            System.err.println("Got positional argument \"" + prompt + "\" without --print.");
            System.err.println("Did you mean one of:");
            System.err.println("  --print \"" + prompt + "\"       # non-interactive single turn");
            System.err.println("Or just omit the argument to drop into the REPL.");
            return 2;
        }
        if (daemon) {
            // headless daemon mode — no REPL, no UI. Just
            // build the engine and hand it to DaemonRunner. The
            // daemon will read JSON-RPC from stdin / write to
            // stdout until the peer closes the pipe.
            // pass the buildEngineForSession
            // closure so the daemon's SessionManager
            // can materialise new engines for the
            // createEngine RPC. Without the closure
            // the factory falls back to
            // refuseNonDefaultFactory (the prior round's
            // minimum scope).
            AetherCodeEngine engine = buildEngine();
            // R361 fix v2: pass BOTH factories so
            // createEngine({sessionId, cwd}) honours
            // spec.cwd() instead of inheriting the
            // daemon's startup cwd. See
            // Main.buildEngineForSession(SessionSpec)
            // and DaemonRunner.buildSessionManager.
            // The 3-arg `this::buildEngineForSession`
            // resolves to buildEngineForSession(SessionSpec)
            // because EngineFactoryWithSpec.create takes
            // a SessionSpec; the 2-arg version
            // resolves to buildEngineForSession(String)
            // because Function<String, …> takes a
            // String.
            // R388d: the git repo for new worktrees is handed
            // over by a SETTER, not as a parameter. The
            // daemon's entry points are addressed by the
            // source-pin gates by "occurrence N of <their
            // signature>", and adding a parameter to one of
            // them silently repoints the gate at a different
            // method. See DaemonRunner.setWorktreeSourceRepo.
            DaemonRunner.setWorktreeSourceRepo(worktreeSourceRepo);
            return DaemonRunner.run(engine,
                    this::buildEngineForSession,   // legacy String → engine
                    this::buildEngineForSession,   // spec SessionSpec → engine
                    null);                         // prebuilt session manager
        }
        if (httpPort > 0) {
            // HTTP+WebSocket daemon mode. One engine, many
            // clients. We use a separate entry point so the run
            // loop blocks on a "server stopped" future rather than
            // stdin EOF.
            // same factory closure as the
            // stdio daemon path; the HTTP server
            // shares the SessionManager across every
            // WebSocket client.
            AetherCodeEngine engine = buildEngine();
            // R361 fix v2: same spec-factory wiring
            // as the stdio path above. Without the
            // spec factory, desktop's
            // createEngine({sessionId, cwd}) RPC
            // silently drops the cwd field and the
            // freshly-materialised engine inherits
            // the daemon's startup cwd.
            // R388d: same hand-over as the stdio path above.
            DaemonRunner.setWorktreeSourceRepo(worktreeSourceRepo);
            return DaemonRunner.runHttp(engine, httpPort,
                    this::buildEngineForSession,
                    this::buildEngineForSession);
        }
        return runRepl();
    }

    /** True when stdin has at least one byte waiting. False on any error —
     *  the caller then falls back to the argv prompt. */
    private static boolean stdinHasData() {
        try {
            return System.in.available() > 0;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /**
     * R747: read the prompt from stdin when it was not given as an argv
     * positional.
     *
     * <p>Two shapes are accepted, matching what schedulers actually send:
     * <ul>
     *   <li>a Claude Code user frame —
     *       {@code {"type":"user","message":{"role":"user","content":[{"type":"text","text":"…"}]}}}
     *       — parsed as JSON and the text extracted;</li>
     *   <li>anything else — treated as the raw prompt text.</li>
     * </ul>
     *
     * <p><b>R382 — the two output shapes need DIFFERENT read strategies.</b>
     *
     * <p>The stream-json shape reads to EOF: the scheduler keeps its end of
     * the pipe open after the prompt (the Claude Code protocol uses the same
     * stdin for {@code control_response} frames), so a single
     * {@code readLine()} is not enough — collect every line and concatenate.
     *
     * <p>The plain (text) shape does NOT need EOF. argv is the documented
     * channel there ({@code --print "…"}), and reading to EOF had a real
     * failure mode: an open-but-silent stdin — a wrapper that starts the
     * process without writing, a CI job with an inherited pipe — blocked the
     * CLI <i>forever</i>. The full Maven suite hit exactly that:
     * {@code MainCliTest.call_rejectsPrintWithoutPrompt} hung the surefire
     * fork on {@code System.in.readLine()} and took the whole
     * {@code mvn install} down with it.
     *
     * <p>So the plain path reads only what is ALREADY buffered
     * ({@link #readBufferedPrompt()}) and otherwise reports the missing
     * prompt (exit 2) — the pre-R747 behaviour. No timeout constant is
     * invented: "is there a byte right now" is a fact we can ask, while
     * "how long should we wait for one" would be a guess.
     */
    String readPromptFromStdin(boolean streamJson) {
        if (System.console() != null && !stdinHasData()) {
            return null;
        }
        if (!streamJson) {
            // plain --print: bounded, never-blocking read.
            return readBufferedPrompt();
        }
        StringBuilder sb = new StringBuilder();
        try (var reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
        } catch (Exception e) {
            // R747: the stream-json stdin path.
            System.err.println("failed to read prompt from stdin: " + e);
            return null;
        }
        String raw = sb.toString().trim();
        if (raw.isEmpty()) return null;
        return extractClaudeUserText(raw);
    }

    /**
     * R382: read the prompt from stdin WITHOUT ever blocking.
     *
     * <p>Reads exactly the bytes that are already buffered and returns them
     * as the prompt; returns {@code null} when nothing is waiting (or when
     * the buffered bytes are blank), which the caller reports as a missing
     * prompt.
     *
     * <p>The read is one byte at a time on purpose. A bulk
     * {@code read(byte[], 0, available)} asks the pipe for N bytes and then
     * BLOCKS for the ones that never arrive; a single-byte {@code read()}
     * returns as soon as that byte is in the buffer.
     *
     * <p>Why this exists: the plain {@code --print} path used to read to
     * EOF, which turned "the peer sent no prompt" into "wait forever".
     */
    private static String readBufferedPrompt() {
        int avail;
        try {
            avail = System.in.available();
        } catch (java.io.IOException e) {
            return null;
        }
        if (avail <= 0) {
            return null;
        }
        byte[] buf = new byte[avail];
        int n = 0;
        for (int i = 0; i < avail; i++) {
            int b;
            try {
                b = System.in.read();
            } catch (java.io.IOException e) {
                break;
            }
            if (b < 0) {
                break;
            }
            buf[n++] = (byte) b;
        }
        String raw = new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8).trim();
        return raw.isEmpty() ? null : raw;
    }

    /**
     * Pull the prompt text out of a Claude Code {@code user} frame. Returns
     * the input unchanged when it is not parseable as such a frame — a
     * plain-text prompt is still a perfectly good prompt.
     */
    private static String extractClaudeUserText(String raw) {
        if (!raw.startsWith("{")) return raw;
        try {
            var node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            var content = node.path("message").path("content");
            if (!content.isArray()) return raw;
            StringBuilder text = new StringBuilder();
            for (var block : content) {
                if ("text".equals(block.path("type").asText())) {
                    if (text.length() > 0) text.append('\n');
                    text.append(block.path("text").asText());
                }
            }
            return text.length() == 0 ? raw : text.toString();
        } catch (Exception ignored) {
            return raw;
        }
    }

    /**
     * R747: unattended run over the Claude Code stream-json protocol.
     *
     * <p>Differences from {@link #runHeadless}:
     * <ul>
     *   <li>stdout carries NDJSON protocol frames only — no human-readable
     *       decoration, no todo dumps, no ANSI. Anything diagnostic goes to
     *       stderr so it cannot corrupt the frame stream.</li>
     *   <li>A terminal {@code type:"result"} frame is guaranteed on every
     *       exit path, including a stalled or thrown run. The scheduler
     *       classifies success from that frame, so a truncated stream must
     *       read as failure rather than as a clean exit.</li>
     * </ul>
     */
    private int runStreamJson(String input) {
        AetherCodeEngine engine = buildEngine();
        ClaudeStreamJsonEmitter emitter = new ClaudeStreamJsonEmitter(System.out);
        int exit = 0;
        try (java.util.stream.Stream<StreamEvent> stream = engine.query(input)) {
            StreamConsumerGuard.Result guard = StreamConsumerGuard.consume(
                    "cli-stream-json",
                    stream.iterator(),
                    emitter::accept,
                    "mode=stream-json",
                    StreamConsumerGuard.timeoutMs());
            if (!emitter.terminalEmitted()) {
                // Fail closed: no result frame from the engine means we
                // cannot claim the task completed. Say why.
                String reason = guard.stalled()
                        ? "consumer_timeout: " + guard.stopReason()
                        : "no_run_end: engine stream ended without RunEnd";
                emitter.finish(true, reason);
                if (guard.stalled()) {
                    LOG.warn("R747: {} — {}", ClaudeStreamJsonEmitter.MARKER, guard.stopReason());
                    System.err.println("aethercode: " + guard.stopReason());
                }
                exit = 1;
            } else if (guard.stalled()) {
                // The engine did emit a terminal event, so the frames are
                // self-consistent; still report the stall for the operator.
                LOG.warn("R747: {} stalled after terminal event — {}",
                        ClaudeStreamJsonEmitter.MARKER, guard.stopReason());
                System.err.println("aethercode: " + guard.stopReason());
                exit = 1;
            }
        } catch (Throwable t) {
            // A throw here never reaches the engine's own handler (we are
            // the outermost consumer), so the terminal frame is ours to
            // write. Without this the scheduler waits out its own timeout.
            String reason = "runtime_exception: "
                    + (t.getMessage() != null ? t.getMessage() : t.getClass().getName());
            emitter.finish(true, reason);
            System.err.println("aethercode: " + reason);
            exit = 1;
        } finally {
            emitter.flush();
        }
        return exit;
    }

    private int runHeadless(String input) {
        AetherCodeEngine engine = buildEngine();
        // print a "📋 TODO (n/m)" block whenever the in-session todo list
        // changes (the model called todo_write). Without this, the user has
        // no idea how the model is breaking down the request or where it is
        // in the plan — the only signal was the final summary at the end.
        java.util.concurrent.atomic.AtomicReference<java.util.List<java.util.Map<String, Object>>> lastTodo =
                new java.util.concurrent.atomic.AtomicReference<>(engine.appState().todoList());
        if (!lastTodo.get().isEmpty()) printTodoList(lastTodo.get(), "📋 existing plan");
        engine.appState().onTodoUpdate(next -> {
            // De-dupe: TodoWriteTool may be called with an identical list as a
            // status refresh; skip those to keep --print output quiet.
            if (sameTodoList(next, lastTodo.get())) return;
            lastTodo.set(next);
            System.out.println();
            printTodoList(next, "📋 TODO plan");
        });
        // R746: the ONE close-only site that gets a bounded wait too.
        //
        // `--print` is the unattended automation entry point: the
        // caller is a script or CI job, not a human watching a TUI.
        // Pre-fix `engine.query(input).forEach(...)` parked inside
        // hasNext() forever if the producer wedged, and nothing
        // rescued it — no session lock to release, no desktop to show
        // a red banner, and System.exit(code) is only reached AFTER
        // runHeadless returns. Ctrl-C interrupts the main thread, but
        // a thread parked in a blocking queue read does not always
        // observe the interrupt, so the documented "Ctrl-C and the
        // process exits" contract degrades to "Ctrl-C and the process
        // hangs". A bounded wait converts that into a clean non-zero
        // exit with a named stopReason.
        //
        // Unlike SubagentOrchestrator / AgentTool / SddOrchestrator,
        // this site is INBOUND (the user is present, the whole process
        // is the consumer), so there is no downstream waiter to leave
        // a terminal event for — the LOG marker + exit code are the
        // signal. See docs/R746-consumer-guard-rollout.md for why this
        // one site was promoted out of the close-only batch.
        try (java.util.stream.Stream<org.aethercode.core.stream.StreamEvent> stream =
                     engine.query(input)) {
            org.aethercode.core.stream.StreamConsumerGuard.Result guard =
                    org.aethercode.core.stream.StreamConsumerGuard.consume(
                            "cli-headless",
                            stream.iterator(),
                            ev -> {
                                if (ev instanceof org.aethercode.core.stream.StreamEvent.TextDelta td) {
                                    System.out.print(td.text());
                                } else if (ev instanceof org.aethercode.core.stream.StreamEvent.ToolUseStart tu) {
                                    // surface tool calls in --print mode. Previously these
                                    // were swallowed (either by spring-ai's internal loop, or by
                                    // the engine's own batching). With proxyToolCalls(true) the
                                    // model emits each tool call as a discrete event before the
                                    // engine runs it; we print "→ toolname(args)" so the user
                                    // sees the agent's plan as it happens. The actual tool result
                                    // is fed back to the model — we don't print it (the model's
                                    // reply to the user covers it).
                                    String argStr = summariseArgs(tu.input());
                                    System.out.println();
                                    System.out.println(ANSI_DIM
                                            + "  → " + tu.name() + "(" + argStr + ")"
                                            + ANSI_RESET);
                                } else if (ev instanceof org.aethercode.core.stream.StreamEvent.RunEnd) {
                                    System.out.println();
                                } else if (ev instanceof org.aethercode.core.stream.StreamEvent.SideNote sn
                                        && ("task".equals(sn.kind()) || "memory".equals(sn.kind()))) {
                                    // print task SideNotes so the user can see the task ID.
                                    // also print memory SideNotes — "recalled N memory file(s)"
                                    // is useful signal that the agent has the right context.
                                    System.out.println(ANSI_DIM
                                            + "  [" + sn.message() + "]" + ANSI_RESET);
                                }
                            },
                            "mode=headless",
                            org.aethercode.core.stream.StreamConsumerGuard.timeoutMs());
            if (guard.stalled()) {
                // LOG AND stderr: --print's stdout is machine-parsed, so
                // the marker goes to stderr as well to stay visible in a
                // CI log that captures both.
                LOG.warn("R746: cli-headless consumer stalled — {}", guard.stopReason());
                System.err.println("aethercode: " + guard.stopReason());
                return 1;
            }
        }
        return 0;
    }

    /** Pretty-print the todo list. Includes a "step N of M" header and
     *  per-item status icons (✓ done / ▶ in progress / ○ pending). */
    private static void printTodoList(java.util.List<java.util.Map<String, Object>> todos, String header) {
        if (todos == null || todos.isEmpty()) return;
        int done = 0, inProgress = 0;
        for (var t : todos) {
            String s = String.valueOf(t.get("status"));
            if ("completed".equals(s)) done++;
            else if ("in_progress".equals(s)) inProgress++;
        }
        System.out.println(header + " — " + done + "/" + todos.size() + " done" + (inProgress > 0 ? " (" + inProgress + " in progress)" : ""));
        int i = 1;
        for (var t : todos) {
            String content = String.valueOf(t.get("content"));
            String s = String.valueOf(t.get("status"));
            String icon = switch (s) {
                case "completed" -> "✓";
                case "in_progress" -> "▶";
                default -> "○";
            };
            System.out.println("  " + icon + " " + i + ". " + content);
            i++;
        }
    }

    /** short summary of tool args for the --print tool-call line. Long
     *  values (multi-line strings, big JSON blobs) are truncated so the
     *  output stays scannable. Returns an empty string when there are no
     *  args, or a compact "k=v, k=v" form otherwise. */
    private static String summariseArgs(java.util.Map<String, Object> args) {
        if (args == null || args.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (var e : args.entrySet()) {
            if (i++ > 0) sb.append(", ");
            sb.append(e.getKey()).append('=');
            Object v = e.getValue();
            if (v == null) { sb.append("null"); continue; }
            String s = v.toString();
            if (s.length() > 40) s = s.substring(0, 37) + "...";
            // strip newlines so a multi-line bash command doesn't break our
            // single-line "→ tool(args)" display.
            s = s.replace('\n', ' ').replace('\r', ' ');
            sb.append(s);
        }
        return sb.toString();
    }

    /** Cheap structural equality for the todo list — same length and each
     *  entry has the same status + content. Avoids re-printing when the
     *  model calls todo_write with an unchanged plan. */
    private static boolean sameTodoList(java.util.List<java.util.Map<String, Object>> a,
                                         java.util.List<java.util.Map<String, Object>> b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            var x = a.get(i); var y = b.get(i);
            if (!String.valueOf(x.get("content")).equals(String.valueOf(y.get("content")))) return false;
            if (!String.valueOf(x.get("status")).equals(String.valueOf(y.get("status")))) return false;
        }
        return true;
    }

    private int runRepl() {
        // the Java REPL (JLine + Lanterna) was retired in favour of
        // the Ink-based TUI (R31+) that ships next to the jar. Running
        // the cli with no arguments now delegates to {@code aethercode tui},
        // which is the canonical interactive surface. Users without Node.js
        // can still drive the engine headlessly via {@code --print "..."}.
        //
        // Why: keeping two interactive surfaces (Java REPL + Ink TUI)
        // doubled the maintenance load and the Java REPL was always the
        // weaker of the two (no markdown, no permission cards, no
        // subagent panel, no slash commands). The TS bundle has had
        // parity (and then some) since R86. The legacy {@code --fullscreen}
        // and {@code --no-fullscreen} flags are dropped — they were
        // only meaningful to the Java REPL.
        TuiCommand tui = new TuiCommand();
        tui.nodeBinary = "node";
        tui.tuiScript = null;
        tui.jarOverride = null;
        tui.tuiArgs = new java.util.ArrayList<>();
        if (noColor) tui.tuiArgs.add("--no-color");
        // The Ink TUI inherits the cli's --cwd so it can resolve
        // project-local rules/skills/agents the same way the daemon would.
        if (cwd != null) {
            tui.tuiArgs.add("--cwd");
            tui.tuiArgs.add(cwd.toString());
        }
        try {
            return tui.call();
        } catch (Exception e) {
            LOG.error("delegating to TuiCommand failed: {}", e.getMessage(), e);
            return 1;
        }
    }

    private AetherCodeEngine buildEngine() {
        // the daemon's SessionManager factory
        // (see DaemonRunner.buildSessionManager) calls
        // back into this method when the user creates a
        // non-default engine. The default engine
        // (returned here) represents the daemon's own
        // session — it MUST have a non-blank sessionId
        // because {@code SessionSpec}'s canonical
        // constructor rejects null/blank (it was added
        // in R361 fix v2 to harden the spec contract
        // against empty-sessionId wire payloads).
        //
        // R362 Round 3 fix: previously this method
        // called {@code buildEngineForSession((String)
        // null)} which threw IllegalArgumentException
        // at startup — the pre-R361 daemon swap dance
        // hid the bug because every session creation
        // restarted the JVM. After R361 fix v2
        // collapsed the swap into a long-lived daemon,
        // the null sessionId at boot time broke the
        // daemon's very first buildEngine() call. The
        // fix is the literal "default" string: the
        // engine's AppState resolves it as the
        // daemon-internal session, the desktop / TUI
        // never references it (they create their own
        // session via createEngine RPC), and the
        // SessionManager treats it as the bucket for
        // legacy callers that omit a sessionId.
        return buildEngineForSession("default");
    }

    /** build a fresh engine with the same
     *  configuration as the CLI flags + providers.yaml
     *  + cwd, but with an explicit sessionId override.
     *  Used by the daemon's SessionManager factory to
     *  materialise new engines on demand (when the user
     *  calls {@code createEngine}). The default path
     *  ({@link #buildEngine}) delegates here with a
     *  null sessionId.
     *
     *  <p>Each call returns a brand-new, fully
     *  initialised engine. Skill / agent registries
     *  are re-scanned for the new engine so a fresh
     *  session sees the latest on-disk state (the
     *  registries auto-reload on a 10s schedule, but
     *  for the explicit createEngine path we want
     *  freshness, not whatever the background thread
     *  last observed). */
    AetherCodeEngine buildEngineForSession(String sessionId) {
        // Legacy 1-arg entry — defaults to the daemon's
        // --cwd. New callers (desktop / TUI per-session
        // cwd) go through {@link #buildEngineForSession(SessionSpec)}
        // so the spec's cwd actually wins. See the
        // SessionManager.EngineFactoryWithSpec wiring in
        // DaemonRunner.buildSessionManager.
        return buildEngineForSession(org.aethercode.sdk.SessionSpec.of(sessionId));
    }

    /**
     * R361 Phase 1 fix: spec-aware factory entry. The
     * daemon's {@code SessionManager} routes {@code createEngine}
     * calls through {@link
     * org.aethercode.sdk.SessionManager.EngineFactoryWithSpec}
     * which delegates here with the {@link SessionSpec} the
     * caller passed (typically {@code {sessionId, cwd}}).
     *
     * <p>Pre-R361 this method took only a {@code sessionId}
     * string; the {@code cwd} field was silently dropped
     * (the factory only read {@link #cwd}). The user
     * reported "切了 cwd 但 engine 还是老 cwd" because every
     * freshly-materialised engine inherited the daemon's
     * default cwd (typically the install dir), not the
     * project the user just picked. The fix: honour
     * {@code spec.cwd()} (or {@code spec.effectiveCwd(this.cwd)}
     * for null/missing). {@code spec.worktree()} is handled
     * the same way (worktree path is treated as a cwd override).
     */
    AetherCodeEngine buildEngineForSession(org.aethercode.sdk.SessionSpec spec) {
        // resolve the per-session cwd. spec.effectiveCwd(this.cwd)
        // falls back to the daemon's --cwd when spec.cwd is
        // null/blank. spec.worktree takes precedence (we
        // pretend it's a cwd — the actual worktree bootstrap
        // is a later round's job).
        java.nio.file.Path sessionCwd = this.cwd;
        if (spec.worktree() != null && !spec.worktree().isBlank()) {
            // ★ R419j: THE BRANCH WAS EMPTY ★ the desktop's
            // WorktreePanel promises "Next new session binds to
            // …", and `createEngine` really does send the
            // worktree — but this branch did nothing except
            // carry a comment that called the integration "out
            // of scope", so the session ran in the DAEMON's cwd
            // and the promise was a lie. A worktree is a cwd
            // override: bind the engine to it.
            //
            // The name is resolved to a path by the protocol
            // layer (it owns the WorktreeManager); what
            // arrives here is already a path. If it is not a
            // directory we say so instead of silently running
            // somewhere else.
            java.nio.file.Path wt;
            try {
                wt = java.nio.file.Paths.get(spec.worktree()).toAbsolutePath().normalize();
            } catch (RuntimeException badPath) {
                LOG.warn("worktree path is not usable, ignoring: {}", spec.worktree());
                wt = null;
            }
            if (wt != null && java.nio.file.Files.isDirectory(wt)) {
                sessionCwd = wt;
            } else if (wt != null) {
                LOG.warn("worktree path is not a directory, ignoring: {}", wt);
            }
        }
        if (spec.cwd() != null && !spec.cwd().isBlank()) {
            sessionCwd = java.nio.file.Paths.get(spec.cwd()).toAbsolutePath().normalize();
        }
        // R-paper-batch7-papercompat-engine: include the 8 paper-compat
        // tools (architecture / saturation / redflag / byzantine / voting
        // / plan) on top of the standard pool. A real business process
        // needs the full set; the LLM can decide at runtime whether to
        // call them based on the user's prompt. We compose the pool
        // here (in aethercode-cli) instead of inside StandardTools
        // because adding a tools → orchestration dependency would
        // create a module cycle.
        // ★ NO COUNT IN THIS COMMENT ★ the standard pool's size moves
        // whenever a tool is added; a number written here is a claim
        // that goes stale, and this comment is where the daemon's tool
        // count is read from. The count lives in StandardTools.all().
        List<Tool> pool = new ArrayList<>(StandardTools.all());
        pool.addAll(new org.aethercode.orchestration.papercompat.PaperCompatTools().buildAll());
        // working-memory tools. The prior round created the
        // WorkingMemoryBuffer but no one was writing to it. These
        // 4 tools let the model actively curate its own per-query
        // scratchpad (TODO / EVIDENCE / PLAN_STEP / etc).
        pool.addAll(org.aethercode.memory.tools.WorkingMemoryTools.all());
        // stateful MCP manager. We use the manager
        // (not the static McpServers.loadFrom) so the
        // file watcher can call {@code reload()} later
        // and the engine's tool pool is updated in place.
        // The tools get the {@code mcp:} prefix so the
        // engine's {@code replaceMcpTools} can find them
        // for an atomic swap on reload.
        McpManager mcp = new McpManager();
        java.nio.file.Path mcpFile = mcpConfig != null
                ? mcpConfig
                : sessionCwd.resolve(".aethercode").resolve("mcp.json");
        for (Tool t : mcp.loadInitial(mcpFile)) {
            if (t.name() != null && t.name().startsWith("mcp:")) {
                pool.add(t);
            } else {
                // The McpServers factory returns tools named
                // "servername__toolname"; the manager
                // preserves that. Add the prefix so the
                // reload handler can find them later.
                pool.add(prefixMcpTool(t));
            }
        }
        // Load project permissions if present.
        java.nio.file.Path settingsFile = sessionCwd.resolve(".aethercode").resolve("settings.json");
        SettingsPermissions perms = SettingsPermissions.loadFrom(settingsFile);
        // R419g: the settings.json "hooks" block. The loader
        // (SettingsHooks) existed with ZERO production call sites,
        // so a project that declared
        //   "hooks": {"PreToolUse": [{"matcher":"bash","action":"deny"}]}
        // got silence: the rule was never registered on any
        // engine, so the tool call went through. The registry
        // ALSO carries the chain's own settings (the per-hook
        // deadline and the fail-closed switch).
        org.aethercode.hooks.HookRegistry hooks = new org.aethercode.hooks.HookRegistry();
        org.aethercode.hooks.SettingsHooks.loadFrom(settingsFile, hooks);

        // R343: resolve providers via the cascade. The pre-R343
        // flat user-home path is gone — the new two-tier
        // config is (1) install-dir/providers.yaml (global)
        // + (2) cwd/.aethercode/providers.yaml (per-project).
        // Both `--providers-yaml` and `AETHERCODE_PROVIDERS_YAML`
        // short-circuit the cascade for ops / CI scripts.
        org.aethercode.core.providers.ProviderRegistry providers =
                resolveProvidersRegistry(sessionCwd);
        org.aethercode.core.providers.ProviderSpec providerSpec = null;
        if (providerName != null && !providerName.isBlank()) {
            providerSpec = providers.get(providerName)
                    .orElseThrow(() -> new RuntimeException(
                            "unknown provider: " + providerName
                                    + " (known: " + providers.list().stream()
                                    .map(org.aethercode.core.providers.ProviderSpec::name)
                                    .toList() + ")"));
        } else if (!providers.list().isEmpty()) {
            // No explicit --provider: default to the first entry
            // in providers.yaml (or the bundled default if the
            // file is missing).
            providerSpec = providers.defaultProvider().orElse(null);
        }

        AetherCodeEngine.Builder b = AetherCodeEngine.builder()
                .cwd(sessionCwd)
                .provider(providerSpec)
                // model resolution order:
                // 1. --model CLI flag (explicit override)
                // 2. AETHERCODE_DEFAULT_MODEL env var
                //    (allows the daemon to default to
                //    MiniMax-M3 without the TUI having
                //    to pass --model every time)
                // 3. provider's defaultModel in providers.yaml
                // 4. legacy fallback: "MiniMax-M3"
                // The CLI flag wins; the env var is
                // for daemon-only deployments where
                // the user never passes --model.
                .model(resolveModel(model, providerSpec))
                .apiKey(apiKey)
                .maxTurnsPerQuery(effectiveMaxTurns())
                // ★ R417: the per-turn TIME budget. Always set explicitly
                // (the CLI resolves the effective value), so 0 really
                // means "unbounded" and the default is the measured ten
                // minutes rather than "whatever the builder's default is".
                .maxTurnSeconds(effectiveMaxTurnSeconds())
                .loopDetector(loopDetectWindow, loopDetectThreshold)
                .contextWindow(contextWindow)
                .permissionMode(permissionMode)
                .permissions(perms)
                // R419g: the registry carries the project's
                // settings.json hooks. The engine adds its
                // built-in safety hooks to the SAME registry
                // (registerBuiltinHookIfAbsent), so the user's
                // rules and the built-in guards live in one
                // chain.
                .hookRegistry(hooks)
                // load the project-level permission matrix from
                // <cwd>/.aethercode/config.json. Falls back to the safe
                // built-in defaults if the file is missing or invalid.
                .permissionMatrix(
                        org.aethercode.config.ConfigEngine.loadFromProjectRoot(sessionCwd)
                                .permissionMatrix)
                // no in-process prompter. A null prompter means
                // "ask" is auto-denied (see ProjectPermissionPolicy), which
                // is the right behaviour for the headless --print path.
                // The daemon / HTTP paths swap a JsonRpcPermissionPrompter
                // in once the dispatcher is wired; the TUI path (runRepl)
                // spawns a separate Node process and never calls
                // buildEngine() at all.
                .tools(pool);
        // install the explicit sessionId when
        // the factory is materialising a new engine.
        // null means "use AppState's default", which
        // the constructor maps to "default". The
        // pre-R361 code referenced a `sessionId`
        // local that doesn't exist in the spec
        // overload — caught by mvn compile after
        // the user's screenshot bug.
        if (spec.sessionId() != null && !spec.sessionId().isBlank()) {
            b.sessionId(spec.sessionId());
        }
        if (maxTokens > 0 || baseUrl != null) {
            // Legacy explicit-options path. Only used
            // when the user passed --base-url or
            // --max-tokens without a provider spec.
            ChatClient.Options opts = providerSpec != null
                    ? new ChatClient.Options(
                            providerSpec.apiKey(),
                            baseUrl != null ? baseUrl : providerSpec.baseUrl(),
                            maxTokens > 0 ? maxTokens : 0,
                            1.0)
                    : SpringAiChatClient.minimaxDefaults();
            if (apiKey != null) opts = opts.withApiKey(apiKey);
            if (maxTokens > 0) opts = opts.withMaxTokens(maxTokens);
            if (baseUrl != null) opts = opts.withBaseUrl(baseUrl);
            b.options(opts);
        }
        if (providerSpec != null) {
            LOG.info("using provider: {} (model: {})", providerSpec.name(),
                    (model == null || model.isBlank()) ? providerSpec.defaultModel() : model);
        }
        // wire the SessionStore into the engine when
        // --sessions-dir is set. The default for HTTP / daemon
        // mode is <cwd>/.aethercode/sessions. Without this
        // wiring, the engine is single-session and the new
        // listSessions / loadSession / createSession /
        // deleteSession RPCs return ENGINE_ERROR (gracefully
        // — they don't crash). The REPL mode already had its
        // own wiring via `repl.withSessions(...)`; this new
        // path lets the daemon use the same store. The REPL
        // path is unchanged so /resume + /fork still work
        // there. */
        if (sessionsDir != null) {
            org.aethercode.core.transcript.SessionStore store =
                    new org.aethercode.core.transcript.SessionStore(sessionsDir);
            b.sessionStore(store);
        }
        // wire the SkillRegistry. The user-tier root
        // defaults to ~/.aethercode/skills (R210 — was ~/.minimax/skills
        // previously; the rename aligns the user-tier with the
        // project-tier name .aethercode/ and matches the existing
        // ~/.aethercode/mcp.json location the daemon already
        // watches). The project-tier root is <cwd>/.aethercode/skills.
        // Both are scanned. --no-skills disables discovery (useful
        // for unit tests). The registry's auto-reload runs
        // every 10s in the background so a newly-added
        // SKILL.md shows up without a daemon restart.
        if (!noSkills) {
            java.util.List<java.nio.file.Path> userSkillDirs = new java.util.ArrayList<>();
            java.nio.file.Path userSkills = resolveAethercodeHome().resolve("skills");
            if (java.nio.file.Files.isDirectory(userSkills)) userSkillDirs.add(userSkills);
            java.util.List<java.nio.file.Path> projectSkillDirs = new java.util.ArrayList<>();
            java.nio.file.Path projectSkills = sessionCwd.resolve(".aethercode").resolve("skills");
            if (java.nio.file.Files.isDirectory(projectSkills)) projectSkillDirs.add(projectSkills);
            b.skillProjectDirs(projectSkillDirs);
            b.skillDirs(userSkillDirs);
        }
        // wire the AgentRegistry from the same AetherCode
        // directory tree. R210 — was ~/.minimax/agents previously,
        // now ~/.aethercode/agents for consistency with the
        // skill / mcp roots. --no-agents disables discovery.
        if (!noAgents) {
            java.nio.file.Path agentsDir = resolveAethercodeHome().resolve("agents");
            if (java.nio.file.Files.isDirectory(agentsDir)) {
                b.agentsDir(agentsDir);
            }
        }
        // enable the AetherCodeAgent create-agent
        // system-prompt fragment by default. The fragment
        // adds explicit "call todo_write first", "batch
        // related tool calls", and "do not stop after the
        // first tool call" rules on top of the existing
        // {@code SystemPrompt.defaultWorkflow()}. The prior
        // behaviour was a model that sometimes skipped the
        // plan step on a fresh session and went straight to
        // one tool call at a time, which the engine then
        // gated on per-tool HIL prompts. The new fragment
        // closes that gap. A user who wants the legacy
        // prompt can pass {@code --no-create-agent} (TBD)
        // or set {@code AETHERCODE_CREATE_AGENT=false} in
        // the environment. The env var is the lightweight
        // opt-out; the CLI flag is for symmetry with the
        // other "off" flags above.
        if (createAgentEnabled()) {
            b.createAgent(true);
        }
        AetherCodeEngine engine = b.build();
        // Same pre-R361 fix as line ~613: log block
        // used to reference a `sessionId` local that
        // didn't exist in the spec overload.
        if (spec.sessionId() != null && !spec.sessionId().isBlank()) {
            LOG.info("Built fresh engine for session {} (model: {}, cwd: {})",
                    spec.sessionId(), engine.appState().mainLoopModel(), sessionCwd);
        }
        // install the MCP manager so the file
        // watcher's reload trigger can call back into
        // it. The manager holds the live client handles
        // (stdio Process, socket conn, etc.) so a
        // reload is a real teardown + re-create, not a
        // no-op.
        engine.mcpManager(mcp);
        // R430: EVERY engine the CLI builds gets the memory wiring.
        // Before this round only the daemon's own engine had one: the
        // headless --print / --stream-json runs and the engines the
        // createEngine RPC materialises had NO memory at all -- no
        // recall injection, no audit trail, no periodic decay, no
        // summary extraction. The store is shared (one truth per memory
        // base); the lifecycle is per engine (it carries per-session
        // state that two concurrent sessions must not overwrite).
        MemoryWiring.installOn(engine, MemoryWiring.memoryBase());
        // ★ R481: THE PERMISSION DECISION TRAIL ★ enabled HERE, not at
        // the daemon -- this builder is the one place EVERY engine the
        // CLI makes passes through (the daemon's own engine included),
        // so enabling it here is what makes the trail cover the
        // headless --print / --stream-json runs and the engines the
        // createEngine RPC materialises too.  Enabling it at the daemon
        // alone would leave those runs un-audited -- the R430 / B38
        // disease in a new place.
        //
        // The producers are the permission policy (the decisions it
        // makes by itself) and the JSON-RPC prompter (the answers a
        // human gave, and the risk auto-approvals); they write to this
        // one process-wide instance, so there is one trail and one
        // file -- never a second copy of the same story.
        try {
            org.aethercode.permission.PermissionAuditLog audit =
                    org.aethercode.permission.PermissionAuditLog.enable(MemoryWiring.memoryBase());
            LOG.info("R481: permission audit trail enabled (file={})", audit.file());
        } catch (RuntimeException e) {
            // an audit trail that cannot be opened must not stop the
            // engine from running
            LOG.warn("R481: permission audit trail not enabled: {}", e.toString());
        }
        return engine;
    }

    /** rename an MCP tool so the engine's
     *  {@code replaceMcpTools} can identify it on
     *  reload. The McpServers factory's
     *  {@code listTools()} returns tools with names
     *  like {@code "filesystem__read_file"}; we prefix
     *  with {@code "mcp:"} so the engine's
     *  {@code toolPool.removeIf(name.startsWith("mcp:"))}
     *  can find them. Returns a delegating {@link Tool}
     *  that overrides the name (and only the name) —
     *  the call / inputSchema / etc. pass through. */
    /**
     * resolve the model id to use for this
     * daemon build. Priority order:
     * <ol>
     *   <li>{@code --model} CLI flag (explicit
     *       override; wins over everything)</li>
     *   <li>{@code AETHERCODE_DEFAULT_MODEL} env var
     *       (allows the daemon to default to
     *       {@code MiniMax-M3} without the TUI
     *       having to pass {@code --model} every
     *       time)</li>
     *   <li>Provider's {@code defaultModel} in
     *       {@code providers.yaml}</li>
     *   <li>Legacy fallback: {@code "MiniMax-M3"}</li>
     * </ol>
     * The legacy fallback is {@code MiniMax-M3}
     * (not {@code MiniMax-M1}) because the user
     * reported the TUI was showing M1 while the
     * daemon was actually configured for M3.
     * Defaulting to M3 makes the daemon side
     * correct out of the box; the TUI can still
     * downgrade via {@code setModel}.
     */
    static String resolveModel(String cliModel,
                                org.aethercode.core.providers.ProviderSpec providerSpec) {
        if (cliModel != null && !cliModel.isBlank()) {
            return cliModel;
        }
        String env = System.getenv("AETHERCODE_DEFAULT_MODEL");
        if (env != null && !env.isBlank()) {
            return env;
        }
        if (providerSpec != null && providerSpec.defaultModel() != null
                && !providerSpec.defaultModel().isBlank()) {
            return providerSpec.defaultModel();
        }
        return "MiniMax-M3";
    }

    /**
     * R416: the effective per-query turn budget.
     *
     * <p>★ WHY THE ENV VAR EXISTS ★ the desktop launches the daemon
     * with a fixed argument list, so a user who wants a hard cap on a
     * long-running agent would otherwise have to rebuild the desktop.
     * The environment reaches the daemon without a rebuild.
     *
     * <p>★ THE PRECEDENCE ★ the command line wins; the env var is
     * consulted only when the flag was left at its default (0 =
     * unbounded). A malformed value is ignored with a warning rather
     * than crashing the daemon at start-up.
     *
     * @return the cap, or 0 for "unbounded"
     */
    int effectiveMaxTurns() {
        return resolveMaxTurns(maxTurns, System.getenv("AETHERCODE_MAX_TURNS"));
    }

    /**
     * R416: resolve the turn budget from the flag and the environment.
     *
     * <p>★ WHY IT IS A STATIC WITH PARAMETERS ★ the environment cannot
     * be set from inside a test, so a method that read
     * {@code System.getenv} directly could only be exercised on a
     * machine that happens to have the variable set. Taking the two
     * values as parameters makes every branch testable.
     *
     * @param cliValue the {@code --max-turns} value (0 = not set)
     * @param envValue the {@code AETHERCODE_MAX_TURNS} value (may be null)
     * @return the cap, or 0 for "unbounded"
     */
    static int resolveMaxTurns(int cliValue, String envValue) {
        if (cliValue > 0) return cliValue;
        if (envValue == null || envValue.isBlank()) return 0;
        try {
            int v = Integer.parseInt(envValue.trim());
            return v > 0 ? v : 0;
        } catch (NumberFormatException e) {
            System.err.println("[aethercode] AETHERCODE_MAX_TURNS is not an integer ("
                    + envValue + ") — ignoring it; the turn budget stays unbounded.");
            return 0;
        }
    }

    /**
     * R417: the effective per-turn TIME budget, in seconds.
     *
     * <p>★ THE PRECEDENCE ★ the flag wins when it is set (≥ 0), the
     * environment is next, and the MEASURED default (ten minutes) is
     * last. ⇒ and the flag's own default is {@code -1} = "not set", so
     * that an explicit {@code --max-turn-seconds 0} (unbounded) is
     * distinguishable from "the user said nothing" — the same
     * distinguishability the RPC and the engine setter have.
     */
    int effectiveMaxTurnSeconds() {
        return resolveMaxTurnSeconds(maxTurnSeconds, System.getenv("AETHERCODE_MAX_TURN_SECONDS"));
    }

    /**
     * R417: resolve the per-turn time budget from the flag and the
     * environment.
     *
     * @param cliValue the {@code --max-turn-seconds} value (-1 = not set)
     * @param envValue the {@code AETHERCODE_MAX_TURN_SECONDS} value (may be null)
     * @return the budget in seconds (0 = unbounded)
     */
    static int resolveMaxTurnSeconds(int cliValue, String envValue) {
        if (cliValue >= 0) return cliValue;
        if (envValue != null && !envValue.isBlank()) {
            try {
                int v = Integer.parseInt(envValue.trim());
                if (v >= 0) return v;
                System.err.println("[aethercode] AETHERCODE_MAX_TURN_SECONDS is negative ("
                        + envValue + ") — ignoring it.");
            } catch (NumberFormatException e) {
                System.err.println("[aethercode] AETHERCODE_MAX_TURN_SECONDS is not an integer ("
                        + envValue + ") — ignoring it.");
            }
        }
        // ★ THE MEASURED DEFAULT ★ 23 of R416's 25 scenarios finished
        // within about three minutes; the two runaway ones were still
        // running at fifteen. Ten minutes sits in that gap.
        return (int) (org.aethercode.core.engine.QueryEngine.DEFAULT_MAX_TURN_MILLIS / 1000L);
    }

    private static Tool prefixMcpTool(Tool original) {
        if (original == null || original.name() == null) return original;
        if (original.name().startsWith("mcp:")) return original;
        final String newName = "mcp:" + original.name();
        final Tool base = original;
        return new Tool() {
            @Override public String name() { return newName; }
            @Override public String description() { return base.description(); }
            @Override public String searchHint() { return base.searchHint(); }
            @Override public java.util.Map<String, Object> inputSchema() { return base.inputSchema(); }
            @Override public boolean isConcurrencySafe(java.util.Map<String, Object> input) {
                return base.isConcurrencySafe(input);
            }
            @Override public boolean isReadOnly(java.util.Map<String, Object> input) {
                return base.isReadOnly(input);
            }
            @Override public boolean isDestructive(java.util.Map<String, Object> input) {
                return base.isDestructive(input);
            }
            @Override public String validateInput(java.util.Map<String, Object> input) {
                return base.validateInput(input);
            }
            @Override public java.util.concurrent.CompletableFuture<ToolResult> call(
                    java.util.Map<String, Object> input, CallContext ctx) {
                return base.call(input, ctx);
            }
            @Override public java.util.concurrent.CompletableFuture<org.aethercode.core.permission.PermissionResult> checkPermissions(
                    java.util.Map<String, Object> input, CallContext ctx) {
                return base.checkPermissions(input, ctx);
            }
            @Override public String userFacingName(java.util.Map<String, Object> input) {
                return base.userFacingName(input);
            }
        };
    }

    /** locate the Mavis data directory. Order:
     *  1. {@code MAVIS_HOME} / {@code MINIMAX_HOME} env var
     *  2. {@code ~/.minimax} (the historical Mavis default)
     *  3. {@code <cwd>/.aethercode} (project-local fallback,
     *     used when the user runs the daemon outside Mavis) */
    private java.nio.file.Path resolveMavisHome() {
        String env = System.getenv("MAVIS_HOME");
        if (env == null || env.isBlank()) env = System.getenv("MINIMAX_HOME");
        if (env != null && !env.isBlank()) {
            return java.nio.file.Path.of(env);
        }
        String home = System.getProperty("user.home", ".");
        return java.nio.file.Path.of(home).resolve(".minimax");
    }

    /** locate the AetherCode user-tier data directory. Order:
     *  1. {@code AETHERCODE_HOME} env var (opt-in override for
     *     sandboxed / multi-user machines where {@code user.home}
     *     is read-only or shared).
     *  2. {@code ~/.aethercode} (the R210 default — was
     *     {@code ~/.minimax} previously; the rename aligns the
     *     user-tier name with the project-tier {@code <cwd>/.aethercode}
     *     and with the {@code ~/.aethercode/mcp.json} / providers.yaml
     *     locations the daemon already uses). The project-tier
     *     counterpart {@code <cwd>/.aethercode/skills/} is
     *     unaffected.
     *
     *  <p>Callers use this to build the user-tier skill / agent
     *  / mcp roots. Old {@code ~/.minimax/skills/} files are NOT
     *  migrated automatically — the user can move them with
     *  `mv ~/.minimax/skills/* ~/.aethercode/skills/` if they had
     *  content there previously.
     */
    private java.nio.file.Path resolveAethercodeHome() {
        String env = System.getenv("AETHERCODE_HOME");
        if (env != null && !env.isBlank()) {
            return java.nio.file.Path.of(env);
        }
        String home = System.getProperty("user.home", ".");
        return java.nio.file.Path.of(home).resolve(".aethercode");
    }

    /**
     * R343: resolve the {@link org.aethercode.core.providers.ProviderRegistry}
     * via the two-tier cascade (install-dir + cwd) or an
     * explicit single-file override.
     *
     * <p>Resolution order:
     * <ol>
     *   <li>{@code --providers-yaml} CLI flag → single file</li>
     *   <li>{@code AETHERCODE_PROVIDERS_YAML} env var → single file</li>
     *   <li>install-dir + cwd cascade (R343 default)</li>
     *   <li>bundled classpath yaml + bundledDefaults() fallback</li>
     * </ol>
     *
     * <p>The cwd is the same value the engine builds against
     * (CLI {@code --cwd} flag or {@code user.dir}). The
     * install dir is resolved from the daemon jar's
     * protection domain unless {@code --install-dir} was
     * passed.
     */
    private org.aethercode.core.providers.ProviderRegistry
            resolveProvidersRegistry(java.nio.file.Path cwd) {
        // 1+2: explicit single-file override (CLI flag wins).
        Path explicit = providersYamlOverride;
        if (explicit == null) {
            String env = System.getenv("AETHERCODE_PROVIDERS_YAML");
            if (env != null && !env.isBlank()) {
                explicit = java.nio.file.Path.of(env);
            }
        }
        if (explicit != null) {
            org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Main.class);
            LOG.info("R343: loading explicit providers.yaml from {}", explicit);
            return org.aethercode.core.providers.ProviderRegistry.loadFrom(explicit);
        }

        // 3: cascade. Install dir defaults to the daemon jar's
        // parent unless --install-dir was passed.
        Path installDir = installDirOverride;
        if (installDir == null) {
            installDir = org.aethercode.core.providers.ProviderRegistry
                    .resolveInstallDir(Main.class);
        }
        // R343: first-install bootstrap. Copies the bundled
        // providers.yaml.sample into <installDir>/providers.yaml
        // when the live file is missing. After the first boot
        // this is a no-op.
        org.aethercode.core.providers.ProviderRegistry
                .ensureSampleInstalled(installDir);
        return org.aethercode.core.providers.ProviderRegistry
                .loadCascade(installDir, cwd);
    }
}
