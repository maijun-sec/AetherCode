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

package org.aethercode.memory;

import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Resolves the on-disk location of the layered memory directories. Mirrors the TS
 * {@code memdir/paths.ts} rules.
 *
 * <ul>
 *   <li>USER     -&gt; {@code <memoryBase>/agent-memory/<agentType>/}</li>
 *   <li>PROJECT  -&gt; {@code <cwd>/.aethercode/agent-memory/<agentType>/}</li>
 *   <li>LOCAL    -&gt; {@code <cwd>/.aethercode/agent-memory-local/<agentType>/}</li>
 * </ul>
 *
 * <p>{@code memoryBase} defaults to {@code $HOME/.aethercode}, overridable via
 * {@code AETHERCODE_MEMORY_DIR}. The {@code agentType} is sanitised (colons -&gt; dashes) so
 * that plug-in namespaced agents can be used as directory names.
 */
public final class MemoryPaths {

    public static final String ENTRYPOINT_NAME = "MEMORY.md";

    /**
     * R419h: the file the STRUCTURED memory entries live in.
     *
     * <p>★ WHY IT IS NOT {@link #ENTRYPOINT_NAME} ★ the entrypoint
     * is a small MARKDOWN INDEX the agent maintains (one line per
     * topic file), and the structured entries are a JSON array.
     * They used to share the path {@code MEMORY.md}, so whichever
     * wrote last destroyed the other: adding one memory entry
     * rewrote the agent's index, and the agent's index rewrite
     * wiped the entries. Two conventions, one filename.
     *
     * <p>⇒ The entries get their own name. The index keeps
     * {@code MEMORY.md} — that is what the agent is told to
     * maintain.
     */
    public static final String ENTRIES_FILENAME = "ENTRIES.json";

    public static final int MAX_ENTRYPOINT_LINES = 200;
    public static final int MAX_ENTRYPOINT_BYTES = 25_000;

    /**
     * R473: the file the SESSION-scoped SUMMARY lives in.
     *
     * <p>★ WHY IT IS NOT {@link #ENTRYPOINT_NAME} ★ the entrypoint is
     * the agent-maintained markdown INDEX of a memory directory, and
     * {@code MemoryRecall} skips it by name on purpose. The session
     * summary is not an index and not an entry list — it is ONE
     * machine-written digest of one conversation — so it gets its own
     * name and its own directory.
     */
    public static final String SESSION_SUMMARY_FILENAME = "SESSION_SUMMARY.md";

    private static final Pattern COLON = Pattern.compile(":");
    /** anything that is not a letter, a digit, a dash or an underscore
     *  becomes a dash. Session ids come from the engine and are opaque
     *  strings, so they may contain anything. ★ DOTS ARE NOT SAFE ★ a
     *  segment of ".." is the parent directory, and ".." inside a
     *  segment is how a path escapes its base -- so the dot is not on
     *  the safe list. */
    private static final Pattern UNSAFE_SEGMENT = Pattern.compile("[^A-Za-z0-9_-]");

    private MemoryPaths() {}

    public static String sanitize(String agentType) {
        return COLON.matcher(agentType).replaceAll("-");
    }

    /**
     * R473: make an opaque string (a session id) safe to use as ONE
     * path segment. Everything outside {@code [A-Za-z0-9_-]} becomes a
     * dash.
     *
     * <p>★ DOTS GO TOO ★ a segment may never be {@code .} or
     * {@code ..}, and may never contain one — that is how a path
     * escapes its base. The cost is that a session id is slightly less
     * recognisable on disk; the benefit is that it cannot address
     * anything but its own directory.
     */
    public static String safeSegment(String raw) {
        if (raw == null || raw.isBlank()) return "unknown";
        String s = UNSAFE_SEGMENT.matcher(raw.strip()).replaceAll("-");
        // a segment of only dashes carries no information
        if (s.isBlank() || s.chars().allMatch(c -> c == '-')) {
            return "unknown";
        }
        return s;
    }

    public static Path memoryBase() {
        String override = System.getenv("AETHERCODE_MEMORY_DIR");
        if (override != null && !override.isBlank()) return Path.of(override);
        return Path.of(System.getProperty("user.home")).resolve(".aethercode");
    }

    public static Path agentMemoryDir(String agentType, MemoryScope scope, Path cwd) {
        // resolve AUTO to a concrete scope (PROJECT in repo,
        // USER otherwise) before computing the path.
        if (scope == MemoryScope.AUTO) scope = scope.resolve(cwd);
        String safe = sanitize(agentType);
        Path base = memoryBase();
        return switch (scope) {
            case USER    -> base.resolve("agent-memory").resolve(safe);
            case PROJECT -> cwd.resolve(".aethercode").resolve("agent-memory").resolve(safe);
            case LOCAL   -> cwd.resolve(".aethercode").resolve("agent-memory-local").resolve(safe);
            // SESSION-scope memory lives in the
            // daemon's SQLite DB, not a per-cwd directory.
            // We return a sentinel path under the memory
            // base so callers that need a non-null Path
            // for the {@code entrypoint} helper get one;
            // the actual storage is the {@code SessionMemoryStore}
            // (see LayeredMemoryStore.sessionStore()).
            case SESSION -> base.resolve("agent-session-memory").resolve(safe);
            case AUTO    -> base.resolve("agent-memory").resolve(safe); // unreachable
        };
    }

    public static Path entrypoint(Path agentMemoryDir) {
        return agentMemoryDir.resolve(ENTRYPOINT_NAME);
    }

    /**
     * R419h: the file the structured memory entries live in —
     * NOT the entrypoint. See {@link #ENTRIES_FILENAME}.
     */
    public static Path entries(Path agentMemoryDir) {
        return agentMemoryDir.resolve(ENTRIES_FILENAME);
    }
}
