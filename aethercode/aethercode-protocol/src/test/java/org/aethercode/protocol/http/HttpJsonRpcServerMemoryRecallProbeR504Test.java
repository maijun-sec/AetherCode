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

import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.protocol.methods.MemoryMethods;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R504: {@code memory/recallProbe} on the HTTP transport.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the HTTP daemon has its OWN hand-written
 * dispatch switch ({@code HttpJsonRpcServer.dispatch}).  A method
 * registered on the stdio dispatcher but missing from that switch is
 * served by one daemon and DEAD in the other -- the R720 {@code
 * memory/*} gap and the R419s {@code ensemble/run} gap had exactly that
 * shape.  The class lives in the HTTP package because
 * {@code dispatchOnce} is package-private.
 *
 * <p>No port is bound and no socket is opened: the test calls the real
 * dispatch path directly.
 */
class HttpJsonRpcServerMemoryRecallProbeR504Test {

    private static Map<String, Object> params() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", "case-1");
        c.put("query", "what did we decide about the gate");
        c.put("relevantIds", List.of("mem-1"));
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("k", 5);
        p.put("cases", List.of(c));
        return p;
    }

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        HttpJsonRpcServer server = new HttpJsonRpcServer(0, engine);
        server.setMemoryMethods(new MemoryMethods());
        return server;
    }

    @Test
    void theProbeIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(new JsonRpcRequest(
                null, "1", "memory/recallProbe", params()));

        assertThat(r.error() == null || r.error().code() != -32601)
                .as("memory/recallProbe is DEAD on the HTTP route (-32601) -- the "
                        + "case arm is missing from HttpJsonRpcServer's dispatch switch");
        assertThat(r.result()).isInstanceOf(Map.class);
    }

    @Test
    void anUnknownMethodStillAnswersMethodNotFound() {
        // The control: without it, the "the route is alive" case above
        // would also pass if dispatchOnce answered literally anything.
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(new JsonRpcRequest(
                null, "1", "definitely-not-a-method", Map.of()));

        assertThat(r.error()).isNotNull();
        assertThat(r.error().code()).isEqualTo(-32601);
    }
}
