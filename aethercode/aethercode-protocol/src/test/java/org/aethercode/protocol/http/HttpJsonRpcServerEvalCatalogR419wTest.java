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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

/**
 * R419w: the eval catalog and the daemon's own report must be routed
 * by the HTTP+WS daemon too.
 *
 * <p>★ WHY THIS GATE EXISTS ★ the HTTP daemon has its OWN
 * hand-written dispatch switch ({@code HttpJsonRpcServer.dispatch}).
 * A method registered on the stdio dispatcher but missing from that
 * switch is served by one daemon and DEAD in the other — the R720
 * {@code memory/*} gap and the R419s {@code ensemble/run} gap had
 * exactly this shape. The desktop talks to the HTTP daemon, so a
 * stdio-only catalog would leave the eval panel with no data on the
 * transport it actually uses.
 *
 * <p>{@code dispatchOnce} is package-private, so this gate lives in
 * the server's own package and calls the real dispatch path — no
 * port is bound and no socket is opened.
 */
class HttpJsonRpcServerEvalCatalogR419wTest {

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        return new HttpJsonRpcServer(0, engine);
    }

    @Test
    void theCatalogIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval/listCategories", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(true, res.get("ok"));
        List<?> cats = (List<?>) res.get("categories");
        assertNotNull(cats);
        assertFalse(cats.isEmpty());
    }

    @Test
    void theDottedCatalogAliasIsRoutedToo() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval.listCategories", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        assertEquals(true, ((Map<?, ?>) r.result()).get("ok"));
    }

    @Test
    void theLastReportIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval/lastReport", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(true, res.get("ok"));
        // no runs yet — and that must NOT read as a score of zero
        assertEquals(0, ((Number) res.get("count")).intValue());
    }
}
