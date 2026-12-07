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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;

import org.aethercode.core.tool.Tool;
import org.aethercode.protocol.http.HttpJsonRpcServer;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R429: the Tier-3 paper-compat surface must be reachable over the HTTP
 * transport the desktop actually speaks.
 *
 * <p>★ WHY THIS TEST EXISTS ★ the eight {@code paperCompat.*} names were
 * registered on the STDIO dispatcher only. The desktop, the TUI and every
 * other HTTP client got {@code -32601 method not found} for all of them.
 *
 * <p>★ WHY IT GOES OVER A SOCKET ★ this test drives the PRODUCTION wiring
 * ({@code DaemonRunner.installPaperCompatSurface}, the same call the daemon
 * makes) and then speaks real JSON-RPC over {@code POST /jsonrpc}. A test
 * that built its own port, or called a package-private method directly,
 * would be structurally incapable of failing — the R371 shape, where the
 * object under test made the assertion vacuous.
 */
class DaemonRunnerPaperCompatHttpR429Test {

    private static final List<String> NAMES = List.of(
            "paperCompat.architecture.recommend",
            "paperCompat.saturation.assess",
            "paperCompat.redflag.inspect",
            "paperCompat.byzantine.observe",
            "paperCompat.byzantine.flagged",
            "paperCompat.byzantine.reset",
            "paperCompat.voting.firstToAheadByK",
            "paperCompat.plan.executeSequence");

    @Test
    void theDaemonWiresThePaperCompatSurfaceOntoTheHttpTransport(@TempDir Path cwd)
            throws Exception {
        int port = pickFreePort();
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        HttpJsonRpcServer http = new HttpJsonRpcServer(port, engine);
        // ★ the PRODUCTION wiring — the daemon calls exactly this.
        DaemonRunner.installPaperCompatSurface(http);
        http.start();
        try {
            String body = post(port, "paperCompat.redflag.inspect",
                    "{\"output\":\"\"}");

            assertFalse(body.contains("-32601"),
                    "paperCompat.redflag.inspect is DEAD on the HTTP transport (-32601): " + body);
            assertFalse(body.contains("unknown method"),
                    "the HTTP transport does not know this method name: " + body);
            assertTrue(body.contains("redFlagged"),
                    "the real PaperCompatRpc must answer over the wire: " + body);
        } finally {
            http.stop();
        }
    }

    @Test
    void everyPaperCompatNameSurvivesTheHttpTransport(@TempDir Path cwd) throws Exception {
        int port = pickFreePort();
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        HttpJsonRpcServer http = new HttpJsonRpcServer(port, engine);
        DaemonRunner.installPaperCompatSurface(http);
        http.start();
        try {
            for (String name : NAMES) {
                String body = post(port, name, "{}");
                assertFalse(body.contains("-32601"),
                        name + " is DEAD on the HTTP transport (-32601): " + body);
                assertFalse(body.contains("unknown method"),
                        name + " is not routed by the HTTP transport: " + body);
            }
        } finally {
            http.stop();
        }
    }

    private static String post(int port, String method, String params) throws Exception {
        String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method
                + "\",\"params\":" + params + "}";
        HttpResponse<String> resp = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/jsonrpc"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, resp.statusCode(),
                "the HTTP route must answer " + method + ": " + resp.body());
        return resp.body();
    }

    private static int pickFreePort() {
        try (var s = new java.net.ServerSocket(0)) {
            return s.getLocalPort();
        } catch (Exception e) {
            throw new RuntimeException("no free port", e);
        }
    }
}
