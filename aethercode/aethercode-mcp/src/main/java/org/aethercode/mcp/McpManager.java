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

package org.aethercode.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.tool.Tool;
import org.aethercode.mcp.socket.SocketMcpClient;
import org.aethercode.mcp.sse.SseMcpClient;
import org.aethercode.mcp.stdio.StdioMcpClient;
import org.aethercode.mcp.websocket.WebSocketMcpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * stateful MCP manager with diff-based hot reload.
 *
 * <p>The legacy {@link McpServers#loadFrom(Path)} was a
 * one-shot static utility: read JSON, spawn processes, return
 * tools, drop the process handles on the floor. There was
 * no way to reload without restarting the daemon — a user
 * who added a new entry to {@code mcp.json} had to bounce
 * the daemon.
 *
 * <p>R132 fixes that:
 * <ol>
 *   <li>The manager holds the live client handles
 *       (each {@code *McpClient} implements {@link AutoCloseable}),
 *       so a reload can call {@code close()} on the removed
 *       servers and free their process / socket / SSE
 *       resources.</li>
 *   <li>The reload is diff-based: the new config is compared
 *       to the old one by server name. Only changed /
 *       removed / added servers are touched, so an
 *       unchanged server keeps its live client and the
 *       engine's tool pool is minimally disrupted.</li>
 *   <li>The manager returns the new tool list to the caller
 *       (typically the engine) so the caller can do an
 *       atomic swap of the tool pool — the live model
 *       never sees a half-loaded set of tools.</li>
 * </ol>
 *
 * <p>Threading: the manager is single-writer (the reload
 * is driven by the file watcher, which fires on one
 * thread). The lock is {@code ReentrantLock} (not
 * {@code synchronized}) so {@link #currentTools()} can
 * grab a read snapshot without blocking the reload.
 *
 * <p>Failure isolation: a single broken server entry
 * doesn't take down the rest. {@link #reload(Path)} catches
 * the per-server exception and logs it; the reload
 * returns a list that may be missing the failed server.
 * The user sees the warning in the daemon log + the
 * {@code mcpReloaded: false} flag on the {@code reloadRegistries}
 * RPC payload.
 */
public final class McpManager {

    private static final Logger LOG = LoggerFactory.getLogger(McpManager.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Live handle for one MCP server. The {@code name} is the
     *  JSON key in {@code mcpServers}; {@code client} is the
     *  connected transport (stdio Process, socket conn, etc.);
     *  {@code tools} is the snapshot taken at start time;
     *  {@code cfgJson} is the canonical JSON of the config
     *  entry this server was started from — it is the cached
     *  side of the reload identity check (see
     *  {@link #configEquals}). R422 added it: before that the
     *  comparison had no config to compare against. */
    public record LiveServer(String name, String type, McpClientHandle client,
                             List<Tool> tools, String cfgJson) {}

    /** tag interface for the four MCP transport
     *  clients. Each has a {@code close()} method but
     *  the original classes don't implement
     *  {@link AutoCloseable}; this wrapper interface
     *  gives the manager a uniform type to work with.
     *  Implementations are simple {@code (Runnable)
     *  close::run} adapters — see the per-transport
     *  helpers in {@link McpManager}. */
    public interface McpClientHandle {
        void close() throws Exception;
    }

    /** Result of a {@link #reload(Path)} call. {@code added},
     *  {@code removed}, {@code changed} count which servers
     *  were touched; {@code tools} is the new tool list to
     *  swap into the engine's tool pool. */
    public record ReloadResult(
            int added,
            int removed,
            int changed,
            int unchanged,
            List<Tool> tools,
            List<String> errors) {

        public int total() { return added + removed + changed + unchanged; }
        public boolean hasErrors() { return !errors.isEmpty(); }
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, LiveServer> byName = new LinkedHashMap<>();
    private final AtomicLong reloadSeq = new AtomicLong(0);

    /** Last {@code ReloadResult} for diagnostics. The
     *  {@code reloadRegistries} RPC surfaces the count
     *  totals to the renderer so a "5 added, 2 removed"
     *  toast can appear in the UI. */
    private volatile ReloadResult lastResult = new ReloadResult(0, 0, 0, 0, List.of(), List.of());

    public McpManager() {}

    /** Read the current tool list. The caller (typically
     *  the engine builder) appends these to its tool pool
     *  before the first model call. Safe to call
     *  concurrently with {@link #reload(Path)} — the list
     *  is an immutable snapshot. */
    public List<Tool> currentTools() {
        lock.lock();
        try {
            List<Tool> all = new ArrayList<>();
            for (LiveServer s : byName.values()) all.addAll(s.tools);
            return List.copyOf(all);
        } finally { lock.unlock(); }
    }

    public long reloadSeq() { return reloadSeq.get(); }
    public ReloadResult lastResult() { return lastResult; }

    /** Initial load. Same semantics as {@link McpServers#loadFrom(Path)}
     *  but the result is stored + the live handles are kept.
     *  Returns the empty list when the file is missing or
     *  empty — a fresh install with no MCP config is the
     *  common case. */
    public List<Tool> loadInitial(Path file) {
        ReloadResult res = doReload(file, Map.of());
        return res.tools;
    }

    /** Diff-based reload. Compares the new config to the
     *  current {@code byName} map, closes removed servers,
     *  starts new ones, refreshes changed ones. The
     *  returned {@code tools} list is the new "all MCP
     *  tools" snapshot; the engine swaps it into the
     *  tool pool atomically.
     *
     *  <p>Identity check: a server is "changed" when the
     *  canonical JSON of its config entry (the value of
     *  {@code mcpServers.<name>}) differs from the one it
     *  was started from. The comparison is text-level, so a
     *  re-ordered key counts as a change while formatting
     *  inside the file does not. We don't do a deep semantic
     *  diff — the user can always set a unique {@code name}
     *  to force a separate lifecycle. */
    public ReloadResult reload(Path file) {
        lock.lock();
        try {
            // Snapshot the current state for the diff. A
            // TreeMap keeps the iteration order stable so
            // a debug-log diff is readable.
            Map<String, LiveServer> prev = new TreeMap<>(byName);
            ReloadResult res = doReload(file, prev);
            reloadSeq.incrementAndGet();
            lastResult = res;
            return res;
        } finally { lock.unlock(); }
    }

    /** Close every live server. Called by the daemon's
     *  graceful-shutdown path. */
    public void closeAll() {
        lock.lock();
        try {
            for (LiveServer s : byName.values()) {
                try { s.client.close(); }
                catch (Exception e) { LOG.warn("close {} failed: {}", s.name, e.getMessage()); }
            }
            byName.clear();
        } finally { lock.unlock(); }
    }

    // ---- internals -------------------------------------------------

    private ReloadResult doReload(Path file, Map<String, LiveServer> prev) {
        // 1. Parse the new config. The TreeMap keeps the
        //    iteration order stable so a re-ordered JSON
        //    file doesn't show up as a "10 changed" event.
        Map<String, Map<String, Object>> next;
        if (file == null || !Files.exists(file)) {
            next = Map.of();
        } else {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> root = MAPPER.readValue(Files.readString(file), Map.class);
                @SuppressWarnings("unchecked")
                Map<String, Object> servers = (Map<String, Object>) root.get("mcpServers");
                if (servers == null) { next = Map.of(); }
                else {
                    next = new TreeMap<>();
                    for (Map.Entry<String, Object> e : servers.entrySet()) {
                        if (e.getValue() instanceof Map<?, ?> m) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> cfg = (Map<String, Object>) m;
                            next.put(e.getKey(), cfg);
                        }
                    }
                }
            } catch (IOException ioe) {
                // The file exists but is unparseable. Treat
                // as "no servers" + report the error. We
                // DON'T close the existing servers — a
                // bad write shouldn't drop live connections.
                LOG.warn("MCP config parse failed for {}: {}", file, ioe.getMessage());
                List<Tool> keepTools = new ArrayList<>();
                for (LiveServer s : byName.values()) keepTools.addAll(s.tools);
                return new ReloadResult(0, 0, 0, byName.size(), List.copyOf(keepTools),
                        List.of("parse: " + ioe.getMessage()));
            }
        }

        // 2. Diff: which entries are added, removed, changed, unchanged.
        int added = 0, removed = 0, changed = 0, unchanged = 0;
        List<String> errors = new ArrayList<>();
        Map<String, LiveServer> updated = new LinkedHashMap<>();

        // Process removals first — closes the live client
        // and frees the resources. We keep the new config
        // separate from the byName map during the loop so
        // a partial failure doesn't half-update state.
        for (String oldName : prev.keySet()) {
            if (!next.containsKey(oldName)) {
                LiveServer old = prev.get(oldName);
                try { old.client.close(); }
                catch (Exception e) { LOG.warn("close removed server {} failed: {}", oldName, e.getMessage()); }
                removed++;
                LOG.info("MCP server '{}' (type={}) removed", oldName, old.type);
            }
        }

        // Process adds + changes.
        for (Map.Entry<String, Map<String, Object>> e : next.entrySet()) {
            String name = e.getKey();
            Map<String, Object> cfg = e.getValue();
            String type = str(cfg.getOrDefault("type", "stdio"));
            LiveServer old = prev.get(name);
            if (old != null && Objects.equals(old.type, type) && configEquals(old, cfg)) {
                // Unchanged: keep the live client + tools.
                updated.put(name, old);
                unchanged++;
                continue;
            }
            // Either new, type changed, or config changed.
            // Close the old client (if any) then start a new
            // one. A failed start leaves the entry absent
            // from `updated` so the engine's tool pool loses
            // that server's tools.
            if (old != null) {
                try { old.client.close(); }
                catch (Exception ce) { LOG.warn("close old server {} failed: {}", name, ce.getMessage()); }
                changed++;
            } else {
                added++;
            }
            try {
                List<Tool> tools = startServer(name, type, cfg);
                updated.put(name, new LiveServer(name, type, lastClientRef[0], tools,
                        canonicalJson(cfg)));
                LOG.info("MCP server '{}' (type={}) started ({} tools)",
                        name, type, tools.size());
            } catch (Exception ex) {
                errors.add(name + ": " + ex.getMessage());
                LOG.warn("failed to start MCP server '{}': {}", name, ex.getMessage());
            }
        }

        // 3. Commit.
        byName.clear();
        byName.putAll(updated);

        // 4. Build the new "all tools" snapshot.
        List<Tool> all = new ArrayList<>();
        for (LiveServer s : byName.values()) all.addAll(s.tools);
        return new ReloadResult(added, removed, changed, unchanged,
                List.copyOf(all), List.copyOf(errors));
    }

    /** A tiny single-element array the startXxx() helpers
     *  write into so {@code doReload} can pair the
     *  {@code client} reference with the {@code tools}
     *  list. legacy the tools were returned and the
     *  client was thrown away; now we keep both. */
    private final McpClientHandle[] lastClientRef = new McpClientHandle[1];

    private List<Tool> startServer(String name, String type, Map<String, Object> cfg) throws Exception {
        return switch (type) {
            case "sse"    -> startSse(cfg);
            case "socket" -> startSocket(cfg);
            case "ws"     -> startWebSocket(cfg);
            default       -> startStdio(cfg);
        };
    }

    /** {@code configEquals} compares the config we are about to
     *  use (Map&lt;String, Object&gt;, straight off disk) with
     *  the config the live server was last started from. The
     *  cached side is the canonical JSON stored on the
     *  {@link LiveServer} ({@code cfgJson}); the new side is
     *  the canonical JSON of the new config. Both sides are
     *  the same kind of thing, so the comparison means
     *  something.
     *
     *  <p>R422: the cached side used to be faked —
     *  {@code attachConfig} returned the first tool's
     *  description, which is a piece of prose and can never
     *  equal a JSON object. The method therefore always
     *  answered "changed", the "unchanged" branch was
     *  unreachable, and every reload closed and restarted
     *  every MCP server — even when the config file was
     *  byte-identical.
     *
     *  <p>The comparison is text-level on purpose (that is the
     *  contract of {@link #reload}): a re-ordered key counts
     *  as a change, while formatting inside the file does
     *  not. When the two sides cannot be compared at all
     *  (unserializable config, no cache) we answer
     *  "changed" — the safe direction: a needless restart
     *  rather than a stale server still running the old
     *  config.
     *
     *  <p>Package-private (R422): the identity check is the
     *  thing that was broken, so it is pinned directly by
     *  the tests instead of only through a live reload. */
    boolean configEquals(LiveServer old, Map<String, Object> newCfg) {
        String cached = old == null ? null : old.cfgJson();
        if (cached == null) return false;
        String fresh = canonicalJson(newCfg);
        if (fresh == null) return false;
        return cached.equals(fresh);
    }

    /** The canonical JSON of one config entry. Both sides of
     *  the reload identity check go through here, so they are
     *  produced by the same serializer and are directly
     *  comparable. Returns {@code null} when the config
     *  cannot be serialized — the caller then treats the
     *  server as changed. */
    private static String canonicalJson(Map<String, Object> cfg) {
        if (cfg == null) return null;
        try {
            return MAPPER.writeValueAsString(cfg);
        } catch (Exception e) {
            LOG.warn("MCP config is not serializable: {}", e.getMessage());
            return null;
        }
    }

    private List<Tool> startStdio(Map<String, Object> cfg) throws Exception {
        String cmd = str(cfg.get("command"));
        if (cmd == null) throw new IllegalArgumentException("stdio server requires 'command'");
        @SuppressWarnings("unchecked")
        List<String> args = (List<String>) cfg.getOrDefault("args", List.of());
        @SuppressWarnings("unchecked")
        Map<String, String> env = (Map<String, String>) cfg.getOrDefault("env", Map.of());
        StdioMcpClient client = new StdioMcpClient(cmd, args, env);
        client.connect();
        lastClientRef[0] = client::close;
        return client.listTools();
    }

    private List<Tool> startSse(Map<String, Object> cfg) throws Exception {
        String url = str(cfg.get("url"));
        if (url == null) throw new IllegalArgumentException("sse server requires 'url'");
        SseMcpClient client = new SseMcpClient(url);
        client.connect();
        lastClientRef[0] = client::close;
        return client.listTools();
    }

    private List<Tool> startSocket(Map<String, Object> cfg) throws Exception {
        String host = str(cfg.get("host"));
        Object portObj = cfg.get("port");
        if (host == null || portObj == null) {
            throw new IllegalArgumentException("socket server requires 'host' and 'port'");
        }
        int port = portObj instanceof Number n ? n.intValue() : Integer.parseInt(portObj.toString());
        SocketMcpClient client = new SocketMcpClient(host, port);
        client.connect();
        lastClientRef[0] = client::close;
        return client.listTools();
    }

    private List<Tool> startWebSocket(Map<String, Object> cfg) throws Exception {
        String url = str(cfg.get("url"));
        if (url == null) throw new IllegalArgumentException("ws server requires 'url'");
        WebSocketMcpClient client = new WebSocketMcpClient(url);
        client.connect();
        lastClientRef[0] = client::close;
        return client.listTools();
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }
}
