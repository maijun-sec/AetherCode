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

package org.aethercode.hooks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Settings-driven hook loader. Reads a {@code hooks} block from the project
 * {@code settings.json} and turns each entry into a registered hook. Modelled after the
 * TS {@code src/utils/settings/hooks.ts}.
 *
 * <p>Format:
 * <pre>
 *   "hooks": {
 *     "PreToolUse": [
 *       { "matcher": "bash", "action": "deny", "reason": "no shell from this project" }
 *     ],
 *     "PostToolUse": [
 *       { "matcher": "*", "action": "log", "path": "~/.aethercode/audit.log" }
 *     ]
 *   }
 * </pre>
 *
 * <p>Supported actions:
 * <ul>
 *   <li>{@code deny} — short-circuits the call with a Block verdict</li>
 *   <li>{@code log} — appends a one-line record to {@code path} (PostToolUse only)</li>
 *   <li>{@code allow} — explicit allow (no-op for the engine but useful for documentation)</li>
 * </ul>
 *
 * <p>★ R502 (H2): WHICH KINDS THIS FILE CAN CONFIGURE ★ the
 * {@code hooks} block understands FOUR keys only — {@code PreToolUse},
 * {@code PostToolUse}, {@code UserPromptSubmit} and {@code Stop}. The
 * remaining {@link Hook.Kind} values ({@code SESSION_IDLE},
 * {@code PRE_MODEL_QUERY}, {@code POST_STREAM_END}) have NO key here
 * and no string-to-enum mapping: a hook of one of those kinds has to be
 * registered programmatically. That is why several places in this
 * repository used to be wrong about it — a comment saying "registered
 * in settings.json" for one of the three named a path that does not
 * exist. Read this paragraph as the one true answer.
 *
 * <p>★ AND THE VERDICT OF A CONFIGURED KIND ★ {@code deny} on a
 * {@code PreToolUse} rule really refuses the tool call. On
 * {@code UserPromptSubmit} it refuses the prompt, so the model is never
 * called. On {@code Stop} it is informational only — the run is already
 * over, so there is no action left to refuse; and the file's own
 * {@code Stop} handler is a log-and-continue, not a gate.
 *
 * <p>★ R419g: TWO SIBLING KEYS CONFIGURE THE CHAIN ITSELF ★
 * besides the per-kind rule lists, the {@code hooks} block may
 * carry:
 * <pre>
 *   "hooks": {
 *     "timeoutMs": 5000,
 *     "failClosed": true,
 *     "PreToolUse": [ ... ]
 *   }
 * </pre>
 * {@code timeoutMs} is the deadline for ONE hook and
 * {@code failClosed} decides what a hook that timed out or threw
 * does (see {@link HookRegistry}). They live in the same block
 * because they are about the same thing — the hook chain — and
 * two blocks would be two places to look.
 */
public final class SettingsHooks {

    private static final Logger LOG = LoggerFactory.getLogger(SettingsHooks.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** the sibling key that carries the per-hook deadline. */
    public static final String TIMEOUT_KEY = "timeoutMs";
    /** the sibling key that carries the fail-closed switch. */
    public static final String FAIL_CLOSED_KEY = "failClosed";

    private SettingsHooks() {}

    /** Load hooks from a settings.json file. Missing file is fine — returns the registry unchanged. */
    public static HookRegistry loadFrom(Path settingsFile, HookRegistry into) {
        if (!Files.exists(settingsFile)) return into;
        try {
            Map<String, Object> raw = MAPPER.readValue(Files.readString(settingsFile), Map.class);
            return loadFromMap(raw, into);
        } catch (IOException e) {
            LOG.warn("failed to read settings hooks: {}", e.getMessage());
            return into;
        }
    }

    @SuppressWarnings("unchecked")
    public static HookRegistry loadFromMap(Map<String, Object> raw, HookRegistry into) {
        if (raw == null) return into;
        Object hooksObj = raw.get("hooks");
        if (!(hooksObj instanceof Map)) return into;
        Map<String, Object> hooks = (Map<String, Object>) hooksObj;
        applyChainSettings(hooks, into);
        registerKind(into, Hook.Kind.PRE_TOOL_USE, (List<Map<String, Object>>) hooks.get("PreToolUse"));
        registerKind(into, Hook.Kind.POST_TOOL_USE, (List<Map<String, Object>>) hooks.get("PostToolUse"));
        registerKind(into, Hook.Kind.USER_PROMPT_SUBMIT, (List<Map<String, Object>>) hooks.get("UserPromptSubmit"));
        registerKind(into, Hook.Kind.STOP, (List<Map<String, Object>>) hooks.get("Stop"));
        return into;
    }

    /**
     * R419g: read the chain's own settings (deadline + fail-closed
     * switch) out of the {@code hooks} block.
     *
     * <p>The rule lists are keyed by hook kind ("PreToolUse" …),
     * so these two keys cannot collide with them.
     */
    private static void applyChainSettings(Map<String, Object> hooks, HookRegistry into) {
        if (into == null) return;
        Object timeout = hooks.get(TIMEOUT_KEY);
        if (timeout instanceof Number n && n.longValue() > 0) {
            into.timeoutMs(n.longValue());
        }
        Object failClosed = hooks.get(FAIL_CLOSED_KEY);
        if (failClosed instanceof Boolean b) {
            into.failClosed(b);
        }
    }

    private static void registerKind(HookRegistry into, Hook.Kind kind, List<Map<String, Object>> rules) {
        if (rules == null) return;
        for (Map<String, Object> rule : rules) {
            String matcher = str(rule.get("matcher"));
            String action = str(rule.get("action"));
            String reason = str(rule.get("reason"));
            String logPath = str(rule.get("path"));
            if (action == null) continue;
            into.register(new SettingsHook(kind, matcher, action, reason, logPath));
        }
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }

    /** One settings-driven hook. */
    private static final class SettingsHook implements Hook {
        private final Kind kind;
        private final String matcher;
        private final String action;
        private final String reason;
        private final String logPath;

        SettingsHook(Kind kind, String matcher, String action, String reason, String logPath) {
            this.kind = kind;
            this.matcher = matcher;
            this.action = action;
            this.reason = reason;
            this.logPath = logPath;
        }

        @Override public Kind kind() { return kind; }

        @Override
        public CompletableFuture<Outcome> run(HookContext ctx) {
            if (!matches(ctx)) return CompletableFuture.completedFuture(new Outcome.Continue());
            return switch (action) {
                case "deny" -> CompletableFuture.completedFuture(
                        new Outcome.Block(reason != null ? reason : "denied by settings hook"));
                case "log" -> {
                    if (logPath != null) {
                        try {
                            String line = String.format("%s\t%s\t%s\t%s%n",
                                    java.time.Instant.now(), kind, ctx.toolName(),
                                    ctx.toolInput() == null ? "" : ctx.toolInput());
                            // ★ R419g: A BARE FILE NAME HAS NO PARENT ★
                            // "audit.log" → getParent() is null →
                            // createDirectories(null) throws NPE → the
                            // hook throws → and now that the chain
                            // fails CLOSED, a NPE in the LOGGING
                            // hook would refuse the tool call. The
                            // log target must never be able to block
                            // the action it is only observing.
                            java.nio.file.Path target = java.nio.file.Path.of(logPath);
                            java.nio.file.Path parent = target.getParent();
                            if (parent != null) {
                                java.nio.file.Files.createDirectories(parent);
                            }
                            java.nio.file.Files.writeString(target, line,
                                    java.nio.file.StandardOpenOption.CREATE,
                                    java.nio.file.StandardOpenOption.APPEND);
                        } catch (IOException | RuntimeException e) {
                            LOG.warn("hook log failed: {}", e.getMessage());
                        }
                    }
                    yield CompletableFuture.completedFuture(new Outcome.Continue());
                }
                default -> CompletableFuture.completedFuture(new Outcome.Continue());
            };
        }

        private boolean matches(HookContext ctx) {
            if (matcher == null || matcher.equals("*") || matcher.isBlank()) return true;
            return matcher.equals(ctx.toolName());
        }
    }
}
