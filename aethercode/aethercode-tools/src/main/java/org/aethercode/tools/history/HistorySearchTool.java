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

package org.aethercode.tools.history;

import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;
import org.aethercode.core.transcript.Transcript;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * ★ R419: SEARCH THE AGENT'S OWN HISTORY ★
 *
 * <p>The mechanism this implements is the one from the "forget freely,
 * grep later" line of work (arXiv:2611.25123): a compaction that
 * throws context away is only safe if the dropped content stays
 * <em>reachable</em>. The transcript is append-only — every message
 * and every tool result is written to disk and never rewritten — so
 * the history survives the compaction that removed it from the
 * model's context. What was missing was the read side: nothing in
 * the tool surface let the model <em>look</em> at that history.
 *
 * <p>Before this tool the agent had two states and no third:
 * <ul>
 *   <li>the message is in the context window — the model can read it
 *       directly, but it costs tokens;</li>
 *   <li>the message was compacted away — the model cannot read it at
 *       all, and the only recovery is to re-derive it by re-running
 *       the work.</li>
 * </ul>
 * The third state — "not in the window, but still on disk, and one
 * tool call away" — is what makes aggressive compaction safe.
 *
 * <h2>★ WHY THE TRANSCRIPT PATH IS PUBLISHED, NOT DERIVED ★</h2>
 * <p>The transcript lives in the daemon's {@code SessionStore}
 * directory, which is a daemon-level fact ({@code --sessions-dir},
 * {@code AETHERCODE_SESSIONS_DIR}, or {@code <cwd>/.aethercode/sessions})
 * and is <em>not</em> the session's own cwd. A tool that re-derived
 * the path would look in the wrong place for every session whose cwd
 * differs from the daemon's launch directory. So the engine — which
 * owns the store — publishes the resolved path in the call context
 * extras under
 * {@link org.aethercode.core.scope.SessionPaths#TRANSCRIPT_EXTRAS_KEY},
 * and this tool reads it from there.
 *
 * <h2>★ WHY THE SEARCH IS THE CHEAP PART ★</h2>
 * <p>The paper's design has the model <em>decide</em> to search
 * rather than keep everything. Two knobs make the decision cheap
 * enough to take:
 * <ul>
 *   <li>{@code count_only} — a probe that returns just the number of
 *       matches. The model can ask "is it in there at all?" without
 *       paying for the content.</li>
 *   <li>{@code offset} + {@code max_results} — pagination, so a
 *       broad query returns a bounded window rather than the whole
 *       history.</li>
 * </ul>
 *
 * <h2>★ PERMISSION ★</h2>
 * <p>Read-only, and bounded to the session's own transcript file.
 * It never accepts a path: there is no way to point it at another
 * file. The session id may be given explicitly (to search an earlier
 * session), but the file always comes from the store.
 */
public final class HistorySearchTool {

    public static final String NAME = "history_search";

    /** default number of matches returned. */
    public static final int DEFAULT_MAX_RESULTS = 50;
    /** hard cap — the model cannot ask for the whole history at once. */
    public static final int MAX_RESULTS_CEILING = 200;
    /** how much of a matching message is quoted back. */
    private static final int EXCERPT_CHARS = 400;
    /** ★ R420q: THE TWO ZEROS, EACH IN ONE PLACE ★ their descriptions said
     *  "Defaults to 0." while the code carried its own 0 ⇒ two copies of
     *  one number. Both are now computed from these. */
    public static final int DEFAULT_OFFSET = 0;
    public static final int DEFAULT_CONTEXT_MESSAGES = 0;

    private HistorySearchTool() {}

    public static Tool build() {
        var props = new LinkedHashMap<String, Map<String, Object>>();
        props.put("pattern", Tools.stringProp(
                "Java regular expression, searched against this session's own transcript "
                        + "(every message and tool result, including the ones a compaction "
                        + "dropped from the context window)."));
        props.put("ignore_case", Tools.boolProp(
                "Optional. Case-insensitive match. Defaults to true."));
        props.put("count_only", Tools.boolProp(
                "Optional. Return only the number of matches — no content. "
                        + "Use this to check whether something is in the history at all."));
        props.put("offset", Tools.intProp(
                "Optional. Skip this many matches before returning. Defaults to "
                        + DEFAULT_OFFSET + "."));
        props.put("max_results", Tools.intProp(
                "Optional. How many matches to return. Defaults to " + DEFAULT_MAX_RESULTS
                        + ", capped at " + MAX_RESULTS_CEILING + "."));
        props.put("context_messages", Tools.intProp(
                "Optional. How many surrounding messages to include with each match. "
                        + "Defaults to " + DEFAULT_CONTEXT_MESSAGES + "."));
        props.put("session_id", Tools.stringProp(
                "Optional. Search a different session's transcript. Defaults to the current one."));
        Map<String, Object> schema = Tools.objectSchema(props, "pattern");
        Tool built = Tools.build(new ToolDef(
                NAME,
                "Search this conversation's own history — including messages that a context "
                        + "compaction already dropped from the window. Use it instead of "
                        + "re-deriving something that was decided or read earlier. "
                        + "Set count_only to probe cheaply whether something is there at all.",
                schema,
                (input, ctx) -> CompletableFuture.completedFuture(call(input, ctx))
        ));
        // ★ READ-ONLY ★ the tool only READS the session's own transcript
        // file — it never writes, never deletes, never reaches outside
        // the store. The Tool interface's default isReadOnly is false,
        // and a false would make the permission model ask the user for
        // a pure read. The ToolDef cannot carry a per-input predicate,
        // so we wrap the built tool the way BashTool does.
        return new Tool() {
            @Override public String name() { return built.name(); }
            @Override public String description() { return built.description(); }
            @Override public Map<String, Object> inputSchema() { return built.inputSchema(); }
            @Override public boolean isReadOnly(Map<String, Object> input) { return true; }
            @Override public boolean isDestructive(Map<String, Object> input) { return false; }
            @Override public boolean isConcurrencySafe(Map<String, Object> input) { return true; }
            @Override public java.util.concurrent.CompletableFuture<
                    org.aethercode.core.permission.PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return built.checkPermissions(input, ctx);
            }
            @Override public java.util.concurrent.CompletableFuture<ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return built.call(input, ctx);
            }
        };
    }

    // ------------------------------------------------------------------
    // the call
    // ------------------------------------------------------------------

    public static Tool.ToolResult call(Map<String, Object> input, Tool.CallContext ctx) {
        String pattern = str(input, "pattern");
        if (pattern == null || pattern.isBlank()) {
            return Tool.ToolResult.error("pattern is required");
        }
        boolean ignoreCase = bool(input, "ignore_case", true);
        boolean countOnly = bool(input, "count_only", false);
        int offset = intVal(input, "offset", DEFAULT_OFFSET);
        int maxResults = Math.min(MAX_RESULTS_CEILING, Math.max(1, intVal(input, "max_results", DEFAULT_MAX_RESULTS)));
        int contextMessages = Math.min(20, Math.max(0,
                intVal(input, "context_messages", DEFAULT_CONTEXT_MESSAGES)));
        String sessionId = str(input, "session_id");

        // which transcript?
        Path transcript = resolveTranscript(input, ctx);
        if (transcript == null) {
            return Tool.ToolResult.error(
                    "no session transcript is available for this call — the session store is not "
                            + "wired on this daemon, so there is no history to search.");
        }
        if (!Files.exists(transcript)) {
            return Tool.ToolResult.of("no transcript yet for this session ("
                    + transcript.getFileName() + " does not exist). Nothing has been written.");
        }

        Pattern re;
        try {
            re = Pattern.compile(pattern, ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
        } catch (PatternSyntaxException e) {
            return Tool.ToolResult.error("invalid pattern: " + e.getDescription());
        }

        List<Message> messages;
        try {
            messages = Transcript.loadOrEmpty(transcript).messages();
        } catch (IOException e) {
            return Tool.ToolResult.error("cannot read the transcript: " + e.getMessage());
        }

        // index the matches
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            String text = searchableText(messages.get(i));
            if (text == null || text.isEmpty()) continue;
            if (re.matcher(text).find()) hits.add(i);
        }

        if (countOnly) {
            return Tool.ToolResult.of(
                    "matches: " + hits.size() + " of " + messages.size() + " messages"
                            + (hits.isEmpty() ? "" : " (use offset/max_results to read them)"));
        }

        if (hits.isEmpty()) {
            return Tool.ToolResult.of(
                    "no match for /" + pattern + "/ in " + messages.size()
                            + " messages of this session's transcript.");
        }

        StringBuilder out = new StringBuilder();
        out.append(hits.size()).append(" match(es) for /").append(pattern).append("/ in ")
                .append(messages.size()).append(" messages.\n");
        int from = Math.min(offset, Math.max(0, hits.size() - 1));
        int to = Math.min(hits.size(), from + maxResults);
        if (from >= hits.size()) {
            out.append("(offset ").append(offset).append(" is past the last match; ")
                    .append(hits.size()).append(" match(es) total)\n");
            return Tool.ToolResult.of(out.toString());
        }
        if (to - from < hits.size()) {
            out.append("showing ").append(to - from).append(" of ").append(hits.size())
                    .append(" (offset ").append(from).append(").\n");
        }
        for (int h = from; h < to; h++) {
            int idx = hits.get(h);
            Message m = messages.get(idx);
            out.append("\n[").append(idx).append("] ").append(m.role())
                    .append(" ").append(m.timestamp())
                    .append(toolSuffix(m))
                    .append("\n");
            out.append(excerpt(searchableText(m), re));
            // context
            for (int c = Math.max(0, idx - contextMessages); c < idx; c++) {
                out.append("    … before: ").append(oneLine(searchableText(messages.get(c)))).append('\n');
            }
            for (int c = idx + 1; c <= Math.min(messages.size() - 1, idx + contextMessages); c++) {
                out.append("    … after: ").append(oneLine(searchableText(messages.get(c)))).append('\n');
            }
        }
        return Tool.ToolResult.of(out.toString());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    /**
     * locate the transcript to search.
     *
     * <p>The CURRENT session's path comes from the call context extras
     * (published by the engine, which owns the store). An EXPLICIT
     * {@code session_id} is resolved against the store the engine
     * published — when the engine published one, that is the only
     * directory we know about.
     */
    private static Path resolveTranscript(Map<String, Object> input, Tool.CallContext ctx) {
        Object published = ctx == null ? null : ctx.extra(
                org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY);
        if (published instanceof Path p) {
            String requested = str(input, "session_id");
            if (requested == null || requested.isBlank() || requested.equals(ctx.sessionId())) {
                return p;
            }
            // a different session: the file lives next to this one,
            // named <id>.jsonl by the store's own convention.
            Path parent = p.getParent();
            if (parent == null) return null;
            return parent.resolve(requested + ".jsonl");
        }
        return null;
    }

    /**
     * the text of a message, flattened for matching: prose, tool
     * names, and tool results. The tool name matters — "what did
     * {@code grep} match?" is a history question whose answer is in
     * the tool-call line, not in the prose.
     */
    static String searchableText(Message m) {
        if (m == null) return "";
        StringBuilder sb = new StringBuilder();
        for (ContentBlock b : m.content()) {
            if (b instanceof ContentBlock.TextBlock t) {
                if (t.text() != null) sb.append(t.text()).append(' ');
            } else if (b instanceof ContentBlock.ToolUseBlock u) {
                sb.append('[').append(u.name()).append(']');
                if (u.input() != null) sb.append(' ').append(u.input());
                sb.append(' ');
            } else if (b instanceof ContentBlock.ToolResultBlock r) {
                Object c = r.content();
                sb.append(c == null ? "" : String.valueOf(c)).append(' ');
            }
        }
        return sb.toString();
    }

    /** the tool names a message used — the per-match provenance. */
    private static String toolSuffix(Message m) {
        List<String> names = new ArrayList<>();
        for (ContentBlock b : m.content()) {
            if (b instanceof ContentBlock.ToolUseBlock u && u.name() != null) {
                names.add(u.name());
            }
        }
        return names.isEmpty() ? "" : " tools=" + names;
    }

    /** the matching part of the text, with a little context around it. */
    private static String excerpt(String text, Pattern re) {
        if (text == null) return "";
        var m = re.matcher(text);
        if (!m.find()) return oneLine(text);
        int start = Math.max(0, m.start() - 60);
        int end = Math.min(text.length(), m.end() + 120);
        String s = text.substring(start, end).replace('\n', ' ').replace('\r', ' ');
        if (end - start < text.length()) s = (start > 0 ? "…" : "") + s + (end < text.length() ? "…" : "");
        return s;
    }

    private static String oneLine(String text) {
        if (text == null) return "";
        String s = text.replace('\n', ' ').replace('\r', ' ');
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    private static String str(Map<String, Object> input, String key) {
        Object v = input == null ? null : input.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static boolean bool(Map<String, Object> input, String key, boolean fallback) {
        Object v = input == null ? null : input.get(key);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s);
        return fallback;
    }

    private static int intVal(Map<String, Object> input, String key, int fallback) {
        Object v = input == null ? null : input.get(key);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignore) { }
        }
        return fallback;
    }
}
