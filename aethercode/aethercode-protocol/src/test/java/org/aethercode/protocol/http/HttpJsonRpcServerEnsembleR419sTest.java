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

package org.aethercode.protocol.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

/**
 * R419s (B9): {@code ensemble/run} must be routed by the HTTP+WS
 * daemon too.
 *
 * <p>★ WHY THIS GATE EXISTS ★ the HTTP daemon has its OWN hand-written
 * dispatch switch ({@code HttpJsonRpcServer.dispatch}). A method
 * registered on the stdio dispatcher but missing from that switch is
 * served by one daemon and DEAD in the other — the {@code switchVariant}
 * shape (R285) and the R720 {@code memory/*} gap. The desktop talks to
 * the HTTP daemon, so a stdio-only ensemble would be a capability the
 * user cannot reach.
 *
 * <p>{@code dispatchOnce} is package-private, so this gate lives in the
 * server's own package and calls the real dispatch path — no port is
 * bound and no socket is opened. The assertion is on the ANSWER: a
 * commented-out arm would still contain the text.
 */
class HttpJsonRpcServerEnsembleR419sTest {

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        return new HttpJsonRpcServer(0, engine);
    }

    @Test
    void ensembleRunIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();
        // No ensemble is wired in this fixture, so the handler says so —
        // which is itself proof the request reached the handler. A DEAD
        // route answers -32601 method not found.
        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "ensemble/run", Map.of()));

        assertNotNull(r.error(), "an unwired ensemble must fail loudly");
        assertNotEquals(-32601, r.error().code(),
                "ensemble/run is DEAD on the HTTP route (-32601) — the case arm is "
                        + "missing from HttpJsonRpcServer's dispatch switch");
        assertTrue(String.valueOf(r.error().message()).contains("ensemble"),
                "the error must name the surface: " + r.error().message());
    }

    @Test
    void anInstalledRunnerAnswersOnHttp() {
        HttpJsonRpcServer server = serverFor();
        server.setEnsembleRunner(params -> Map.of(
                "ok", true,
                "strategy", "vote",
                "winner", "THE ANSWER"));

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "ensemble/run", Map.of("prompt", "p")));

        assertNotNull(r.result(), "the installed runner must answer: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(true, res.get("ok"));
        assertEquals("THE ANSWER", res.get("winner"));
    }
}
