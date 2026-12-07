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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R422: the reload identity check must compare the new config
 * against the config the live server was started from.
 *
 * <p>Before R422 {@link McpManager#configEquals} compared the
 * first tool's <em>description</em> (a piece of prose) with the
 * new config's JSON (an object) — two unrelated things, so it
 * always answered "changed". The "unchanged" branch was
 * therefore unreachable: every reload closed and restarted
 * every MCP server, even when the config file was
 * byte-identical, and {@code ReloadResult.unchanged} was
 * structurally pinned at 0.
 *
 * <p>These tests drive a fake MCP server over a local TCP
 * socket and count the connections it accepts: a server that
 * keeps its live client must NOT be reconnected. Counting
 * connections is the point — the bug was not in the counters,
 * it was in the process being restarted.
 */
class McpManagerReloadIdentityR422Test {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ---- the identity check, pinned directly ------------------------

    @Test
    void configEquals_comparesTheCachedConfig_notTheToolDescription() {
        McpManager mgr = new McpManager();
        // LinkedHashMap on purpose: the comparison is text-level, so the
        // map's iteration order IS part of the value. (The production
        // config map comes from Jackson's parser, which keeps the file's
        // key order — Map.of would randomise it per JVM run.)
        Map<String, Object> cached = new LinkedHashMap<>();
        cached.put("type", "socket");
        cached.put("host", "127.0.0.1");
        // The tool description is deliberately a DIFFERENT config's JSON:
        // under the old implementation this string was what the cached
        // side of the comparison was made of.
        Tool decoy = toolWithDescription("{\"type\":\"stdio\"}");
        McpManager.LiveServer live = new McpManager.LiveServer(
                "fake", "socket", () -> { }, List.of(decoy),
                "{\"type\":\"socket\",\"host\":\"127.0.0.1\"}");

        assertTrue(mgr.configEquals(live, cached),
                "the cached config must match the new config");
        assertFalse(mgr.configEquals(live, Map.of("type", "stdio", "host", "127.0.0.1")),
                "a different config must not match");
    }

    @Test
    void configEquals_withoutACachedConfig_answersChanged() {
        McpManager mgr = new McpManager();
        McpManager.LiveServer live = new McpManager.LiveServer(
                "fake", "socket", () -> { }, List.of(), null);
        assertFalse(mgr.configEquals(live, Map.of("type", "socket")),
                "no cached config must fall on the safe side (changed)");
    }

    // ---- the behaviour, driven through a live reload ----------------

    @Test
    void reload_withIdenticalConfig_keepsTheLiveClient(@TempDir Path tmp) throws Exception {
        try (FakeMcpServer fake = new FakeMcpServer()) {
            Path file = tmp.resolve("mcp.json");
            writeConfig(file, entryBody(fake.port(), null));
            McpManager mgr = new McpManager();

            assertEquals(1, mgr.loadInitial(file).size(), "the fake server offers one tool");
            fake.awaitConnections(1, 5_000);

            McpManager.ReloadResult res = mgr.reload(file);

            assertEquals(0, res.added(), "an unchanged config must not add a server");
            assertEquals(0, res.removed(), "an unchanged config must not remove a server");
            assertEquals(0, res.changed(), "an unchanged config must not restart a server");
            assertEquals(1, res.unchanged(), "an unchanged config belongs in the unchanged bucket");

            Thread.sleep(300);
            assertEquals(1, fake.connections(),
                    "an unchanged config must keep the live client (no second connection)");
            assertEquals(1, mgr.currentTools().size(), "the tool list survives an unchanged reload");
        }
    }

    @Test
    void reload_withChangedConfig_restartsThatServer(@TempDir Path tmp) throws Exception {
        try (FakeMcpServer fake = new FakeMcpServer()) {
            Path file = tmp.resolve("mcp.json");
            writeConfig(file, entryBody(fake.port(), null));
            McpManager mgr = new McpManager();
            mgr.loadInitial(file);
            fake.awaitConnections(1, 5_000);

            // Same server, one extra env var: the config changed, so the
            // server must be restarted.
            writeConfig(file, entryBody(fake.port(), "\"EXTRA\": \"1\""));
            McpManager.ReloadResult res = mgr.reload(file);

            assertEquals(1, res.changed(), "a changed config must restart the server");
            assertEquals(0, res.unchanged());
            assertEquals(0, res.added());
            assertEquals(0, res.removed());
            fake.awaitConnections(2, 5_000);
            assertEquals(2, fake.connections(), "a changed config opens a second connection");
            assertEquals(1, mgr.currentTools().size(), "the restarted server offers its tool again");
        }
    }

    @Test
    void reload_withReorderedKeys_countsAsChanged(@TempDir Path tmp) throws Exception {
        // The identity check is text-level on purpose (that is the
        // documented contract of McpManager.reload): a re-ordered key
        // is a change. Pinned here so the contract cannot silently
        // turn into a semantic diff later.
        try (FakeMcpServer fake = new FakeMcpServer()) {
            Path file = tmp.resolve("mcp.json");
            writeConfig(file, "\"type\": \"socket\", \"host\": \"127.0.0.1\", \"port\": " + fake.port());
            McpManager mgr = new McpManager();
            mgr.loadInitial(file);
            fake.awaitConnections(1, 5_000);

            writeConfig(file, "\"host\": \"127.0.0.1\", \"port\": " + fake.port() + ", \"type\": \"socket\"");
            McpManager.ReloadResult res = mgr.reload(file);

            assertEquals(1, res.changed(), "a re-ordered key is a change");
            assertEquals(0, res.unchanged());
        }
    }

    @Test
    void reload_withReformattedFile_keepsTheLiveClient(@TempDir Path tmp) throws Exception {
        // The other half of the text-level contract: formatting inside
        // the file is NOT a change, because both sides are compared as
        // parsed config entries, not as file bytes.
        try (FakeMcpServer fake = new FakeMcpServer()) {
            Path file = tmp.resolve("mcp.json");
            writeConfig(file, entryBody(fake.port(), null));
            McpManager mgr = new McpManager();
            mgr.loadInitial(file);
            fake.awaitConnections(1, 5_000);

            Files.writeString(file, "{\n\t\"mcpServers\"\t:\n\t{\n\t\t\"fake\"\t:\n\t\t{"
                    + " \"type\": \"socket\", \"host\": \"127.0.0.1\", \"port\": " + fake.port() + " }\n\t}\n}\n");
            McpManager.ReloadResult res = mgr.reload(file);

            assertEquals(1, res.unchanged(), "reformatting the file is not a config change");
            assertEquals(0, res.changed());
        }
    }

    // ---- helpers ----------------------------------------------------

    private static String entryBody(int port, String envVar) {
        StringBuilder sb = new StringBuilder();
        sb.append("\"type\": \"socket\", \"host\": \"127.0.0.1\", \"port\": ").append(port);
        if (envVar != null) {
            sb.append(", \"env\": { ").append(envVar).append(" }");
        }
        return sb.toString();
    }

    private static void writeConfig(Path file, String entryBody) throws IOException {
        Files.writeString(file, "{\n  \"mcpServers\": {\n    \"fake\": {\n      "
                + entryBody + "\n    }\n  }\n}\n");
    }

    private static Tool toolWithDescription(String description) {
        return Tools.build(new ToolDef(
                "fake__tool",
                description,
                Map.of("type", "object"),
                (input, ctx) -> CompletableFuture.completedFuture(Tool.ToolResult.of("ok"))));
    }

    /**
     * A minimal line-delimited JSON-RPC MCP server. It answers
     * {@code initialize} and {@code tools/list} and counts the
     * connections it accepted — that count is how the tests see
     * whether a server was restarted.
     */
    private static final class FakeMcpServer implements AutoCloseable {

        private final ServerSocket server;
        private final AtomicInteger connections = new AtomicInteger();

        FakeMcpServer() throws IOException {
            server = new ServerSocket(0);
            Thread acceptor = new Thread(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket s = server.accept();
                        connections.incrementAndGet();
                        Thread worker = new Thread(() -> serve(s));
                        worker.setDaemon(true);
                        worker.start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
        }

        int port() { return server.getLocalPort(); }

        int connections() { return connections.get(); }

        void awaitConnections(int expected, long timeoutMillis) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutMillis;
            while (connections.get() < expected && System.currentTimeMillis() < deadline) {
                Thread.sleep(25);
            }
        }

        private void serve(Socket socket) {
            try (Socket sock = socket;
                 BufferedReader in = new BufferedReader(
                         new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
                 PrintStream out = new PrintStream(sock.getOutputStream(), true, StandardCharsets.UTF_8)) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.isBlank()) continue;
                    JsonNode req = MAPPER.readTree(line);
                    long id = req.path("id").asLong();
                    String method = req.path("method").asText("");
                    ObjectNode resp = MAPPER.createObjectNode();
                    resp.put("jsonrpc", "2.0");
                    resp.put("id", id);
                    if ("initialize".equals(method)) {
                        resp.putObject("result").put("protocolVersion", "2025-06-18");
                    } else if ("tools/list".equals(method)) {
                        ObjectNode tool = resp.putObject("result").putArray("tools").addObject();
                        tool.put("name", "ping");
                        tool.put("description", "pong");
                        tool.putObject("inputSchema").put("type", "object");
                    } else {
                        resp.putObject("result");
                    }
                    out.println(MAPPER.writeValueAsString(resp));
                }
            } catch (Exception ignored) {
                // the client closed the connection — nothing to do
            }
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }
}
