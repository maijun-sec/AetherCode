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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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

import java.nio.file.Path;
import java.util.Map;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

/**
 * R419u: {@code eval/judge} must be routed by the HTTP+WS daemon too.
 *
 * <p>★ WHY THIS GATE EXISTS ★ the HTTP daemon has its OWN hand-written
 * dispatch switch ({@code HttpJsonRpcServer.dispatch}). A method
 * registered on the stdio dispatcher but missing from that switch is
 * served by one daemon and DEAD in the other — the R720 {@code
 * memory/*} gap and the R419s {@code ensemble/run} gap had exactly
 * this shape. The desktop talks to the HTTP daemon, so a stdio-only
 * judge would be a capability the user cannot reach.
 *
 * <p>{@code dispatchOnce} is package-private, so this gate lives in the
 * server's own package and calls the real dispatch path — no port is
 * bound and no socket is opened. The assertion is on the ANSWER: a
 * commented-out arm would still contain the text.
 */
class HttpJsonRpcServerEvalJudgeR419uTest {

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        return new HttpJsonRpcServer(0, engine);
    }

    @Test
    void evalJudgeIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval/judge", Map.of()));

        // An empty body is refused BY THE HANDLER (ok:false inside the
        // payload), not by the router. A dead route answers -32601.
        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(false, res.get("ok"));
        assertNotNull(res.get("error"));
    }

    @Test
    void theDottedAliasIsRoutedToo() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval.judge", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        assertEquals(false, ((Map<?, ?>) r.result()).get("ok"));
    }

    @Test
    void aWellFormedRequestIsAnswered() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(new JsonRpcRequest(null, "1", "eval/judge",
                Map.of("request", Map.of(
                        "id", "A2.1.1",
                        "category", "A2",
                        "description", "d",
                        "input", Map.of("user_message", "hi")))));

        // The engine in this fixture has no model, so the judge call
        // fails — but it must fail INSIDE the handler, which is the
        // point: the route is live. A dead route would answer
        // -32601 method not found.
        if (r.error() != null) {
            assertNotEquals(-32601, r.error().code(),
                    "eval/judge must not answer method-not-found");
        } else {
            assertEquals(true, ((Map<?, ?>) r.result()).get("ok"));
        }
    }
}
