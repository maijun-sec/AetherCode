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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

/**
 * R419y: the comparison must be routed by the HTTP daemon too.
 *
 * <p>★ WHY THIS GATE EXISTS ★ the HTTP daemon has its OWN hand-written
 * dispatch switch. A method registered on the stdio dispatcher but
 * missing from that switch is served by one daemon and DEAD in the
 * other — the R720 {@code memory/*} gap and the R419s
 * {@code ensemble/run} gap had exactly this shape. The desktop talks
 * to the HTTP daemon, so a stdio-only comparison would leave the eval
 * panel without the one number it cannot compute itself.
 */
class HttpJsonRpcServerEvalUncertaintyR419yTest {

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        return new HttpJsonRpcServer(0, engine);
    }

    @Test
    void theComparisonIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval/compare", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(true, res.get("ok"));
        // nothing to compare yet — and that is said, not faked
        assertEquals(false, res.get("comparable"));
    }

    @Test
    void theDottedAliasIsRoutedToo() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval.compare", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        assertEquals(true, ((Map<?, ?>) r.result()).get("ok"));
    }

    @Test
    void theLastReportStillCarriesTheUncertainty() {
        HttpJsonRpcServer server = serverFor();

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "eval/lastReport", Map.of()));

        assertNotNull(r.result(), "the route must answer, not stay silent: " + r);
        Map<?, ?> res = (Map<?, ?>) r.result();
        assertEquals(true, res.get("ok"));
        assertEquals(0, ((Number) res.get("count")).intValue());
        // ★ "no runs" is not "a report of zeroes" ★ there is nothing to
        // carry an interval yet, and the report says so by being empty.
        assertTrue(((Map<?, ?>) res.get("report")).isEmpty(),
                "no runs yet — there is no report to carry an interval");
    }
}
