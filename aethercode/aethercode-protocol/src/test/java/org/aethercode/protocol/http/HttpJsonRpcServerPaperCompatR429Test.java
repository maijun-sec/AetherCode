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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.protocol.methods.PaperCompatPort;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;

/**
 * R429: the eight {@code paperCompat.*} names must be routed by the
 * HTTP+WS daemon too.
 *
 * <p>★ THE DEFECT THIS PINS ★ the eight names were registered on the STDIO
 * dispatcher only ({@code PaperCompatRpc.register}). The desktop, the TUI
 * and every other HTTP client talk to the HTTP daemon, so all eight
 * answered {@code -32601 method not found}: a capability that existed in
 * the product and could not be reached by the app the user actually runs.
 * The same shape as R720's {@code memory/*} gap and R367's
 * {@code permission/*} gap, one surface over.
 *
 * <p>★ WHY THE ASSERTION IS ON THE ANSWER ★ {@code dispatchOnce} is
 * package-private, so this gate lives in the server's own package and
 * calls the real dispatch path — no port is bound and no socket is opened.
 * A commented-out arm would still contain the text; only the answer
 * distinguishes a live route from a dead one.
 *
 * <p>★ WHY "NOT CONFIGURED" IS NOT -32601 ★ an unwired surface answers a
 * loud envelope, because "this daemon does not carry the surface" and "the
 * method name does not exist" are DIFFERENT claims. A client that cannot
 * tell them apart will report the wrong one.
 */
class HttpJsonRpcServerPaperCompatR429Test {

    private static final List<String> NAMES = List.of(
            "paperCompat.architecture.recommend",
            "paperCompat.saturation.assess",
            "paperCompat.redflag.inspect",
            "paperCompat.byzantine.observe",
            "paperCompat.byzantine.flagged",
            "paperCompat.byzantine.reset",
            "paperCompat.voting.firstToAheadByK",
            "paperCompat.plan.executeSequence");

    private HttpJsonRpcServer serverFor() {
        AetherCodeEngine engine = AetherCodeEngine.builder()
                .cwd(Path.of(".").toAbsolutePath())
                .build();
        return new HttpJsonRpcServer(0, engine);
    }

    @Test
    void everyPaperCompatNameIsRoutedOnHttp() {
        HttpJsonRpcServer server = serverFor();

        for (String name : NAMES) {
            JsonRpcResponse r = server.dispatchOnce(
                    new JsonRpcRequest(null, "1", name, Map.of()));

            assertNull(r.error(),
                    name + " must be ROUTED on the HTTP transport, not rejected: " + r.error());
            @SuppressWarnings("unchecked")
            Map<String, Object> res = (Map<String, Object>) r.result();
            assertEquals(false, res.get("ok"),
                    name + " must answer 'not configured' when no port is installed: " + res);
            assertTrue(String.valueOf(res.get("reason")).contains("paper-compat"),
                    "the refusal must name the surface: " + res);
        }
    }

    @Test
    void anInstalledPortAnswersOnHttp() {
        HttpJsonRpcServer server = serverFor();
        server.setPaperCompatPort(new StubPort());

        JsonRpcResponse r = server.dispatchOnce(
                new JsonRpcRequest(null, "1", "paperCompat.redflag.inspect", Map.of()));

        assertNull(r.error(), "the installed port must answer: " + r);
        @SuppressWarnings("unchecked")
        Map<String, Object> res = (Map<String, Object>) r.result();
        assertEquals("STUB", res.get("marker"));
        assertEquals("paperCompat.redflag.inspect", res.get("method"));
    }

    @Test
    void everyNameReachesItsOwnPortMethod() {
        HttpJsonRpcServer server = serverFor();
        server.setPaperCompatPort(new StubPort());

        for (String name : NAMES) {
            JsonRpcResponse r = server.dispatchOnce(
                    new JsonRpcRequest(null, "1", name, Map.of()));
            assertNull(r.error(), name + " must be routed: " + r);
            @SuppressWarnings("unchecked")
            Map<String, Object> res = (Map<String, Object>) r.result();
            assertEquals(name, res.get("method"),
                    name + " must reach ITS OWN handler — a copy-paste slip in the "
                            + "switch would answer the wrong question");
        }
    }

    /** A port that only says which method it was — enough to prove the
     *  route reaches the RIGHT handler. */
    private static final class StubPort implements PaperCompatPort {
        @Override
        public Object architectureRecommend(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.architecture.recommend");
        }

        @Override
        public Object saturationAssess(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.saturation.assess");
        }

        @Override
        public Object redflagInspect(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.redflag.inspect");
        }

        @Override
        public Object byzantineObserve(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.byzantine.observe");
        }

        @Override
        public Object byzantineFlagged(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.byzantine.flagged");
        }

        @Override
        public Object byzantineReset(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.byzantine.reset");
        }

        @Override
        public Object votingFirstToAheadByK(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.voting.firstToAheadByK");
        }

        @Override
        public Object planExecuteSequence(Object params) {
            return Map.of("marker", "STUB", "method", "paperCompat.plan.executeSequence");
        }
    }
}
