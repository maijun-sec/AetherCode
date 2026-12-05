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

package org.aethercode.protocol.server;

import org.aethercode.protocol.jsonrpc.JsonRpcError;
import org.aethercode.protocol.jsonrpc.JsonRpcMessage;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * tests for the dispatcher — registration, routing, error
 * handling, notifications, parallel execution.
 */
class JsonRpcDispatcherTest {

    private CopyOnWriteArrayList<JsonRpcMessage> outbox;
    private JsonRpcDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        outbox = new CopyOnWriteArrayList<>();
        dispatcher = new JsonRpcDispatcher(outbox::add);
    }

    @AfterEach
    void tearDown() {
        dispatcher.shutdown();
    }

    @Test
    void registeredMethod_routedAndResultReturned() throws Exception {
        dispatcher.register("echo", (m, p) -> p);
        dispatcher.dispatch(new JsonRpcRequest(
                JsonRpcMessage.VERSION, 1, "echo", Map.of("hello", "world")));
        // Give the worker a moment to finish (it's async).
        for (int i = 0; i < 50 && outbox.isEmpty(); i++) Thread.sleep(20);
        assertEquals(1, outbox.size());
        JsonRpcResponse resp = (JsonRpcResponse) outbox.get(0);
        assertEquals(1, resp.id());
        assertNotNull(resp.result());
    }

    @Test
    void unknownMethod_returnsMethodNotFound() throws Exception {
        dispatcher.dispatch(new JsonRpcRequest(
                JsonRpcMessage.VERSION, 7, "nope", null));
        for (int i = 0; i < 50 && outbox.isEmpty(); i++) Thread.sleep(20);
        JsonRpcResponse resp = (JsonRpcResponse) outbox.get(0);
        assertEquals(7, resp.id());
        assertNotNull(resp.error());
        assertEquals(JsonRpcError.METHOD_NOT_FOUND, resp.error().code());
    }

    @Test
    void handlerThrows_unknownException_returnsInternalError() throws Exception {
        dispatcher.register("boom", (m, p) -> { throw new RuntimeException("kaboom"); });
        dispatcher.dispatch(new JsonRpcRequest(JsonRpcMessage.VERSION, 9, "boom", null));
        for (int i = 0; i < 50 && outbox.isEmpty(); i++) Thread.sleep(20);
        JsonRpcResponse resp = (JsonRpcResponse) outbox.get(0);
        assertEquals(JsonRpcError.INTERNAL_ERROR, resp.error().code());
        assertTrue(resp.error().message().contains("kaboom"));
    }

    @Test
    void handlerThrows_protocolException_preservesErrorCode() throws Exception {
        dispatcher.register("forbidden", (m, p) -> {
            throw new org.aethercode.protocol.jsonrpc.JsonRpcProtocolException(
                    "no!", JsonRpcError.of(JsonRpcError.PERMISSION_DENIED, "nope"));
        });
        dispatcher.dispatch(new JsonRpcRequest(JsonRpcMessage.VERSION, 11, "forbidden", null));
        for (int i = 0; i < 50 && outbox.isEmpty(); i++) Thread.sleep(20);
        JsonRpcResponse resp = (JsonRpcResponse) outbox.get(0);
        assertEquals(JsonRpcError.PERMISSION_DENIED, resp.error().code());
    }

    @Test
    void notification_doesNotGenerateResponse() throws Exception {
        CopyOnWriteArrayList<JsonRpcMessage> got = new CopyOnWriteArrayList<>();
        dispatcher.register("ping", (m, p) -> { got.add(new JsonRpcNotification(
                JsonRpcMessage.VERSION, "pong", null)); return null; });
        dispatcher.dispatch(new JsonRpcNotification(JsonRpcMessage.VERSION, "ping", null));
        for (int i = 0; i < 50 && got.isEmpty(); i++) Thread.sleep(20);
        assertEquals(1, got.size());
        assertEquals(0, outbox.size(), "notifications must not produce responses");
    }

    @Test
    void unknownNotification_doesNotError() throws Exception {
        // The dispatcher must accept unknown notifications per JSON-RPC 2.0.
        dispatcher.dispatch(new JsonRpcNotification(JsonRpcMessage.VERSION, "futureThing", null));
        Thread.sleep(50);
        assertEquals(0, outbox.size(), "no response sent for unknown notification");
    }

    @Test
    void multipleRequests_handledInParallel() throws Exception {
        // ★ THE PROPERTY IS "THEY OVERLAP", NOT "IT WAS FAST" ★ a
        // wall-clock budget measures the MACHINE, not the dispatcher:
        // on a loaded box both handlers can start half a second late
        // and still be perfectly parallel — the old budget (250ms for
        // two 100ms sleeps) could not tell "serialised" from "slow",
        // because serialised would be 200ms. It flaked red on a busy
        // machine and passed on an idle one.
        //
        // So record when each handler ran and assert the intervals
        // OVERLAP. That is the property, and it is what a serial
        // dispatcher cannot fake.
        List<long[]> spans = new CopyOnWriteArrayList<>();
        dispatcher.register("slow", (m, p) -> {
            long start = System.currentTimeMillis();
            Thread.sleep(200L);
            long end = System.currentTimeMillis();
            spans.add(new long[]{start, end});
            return Map.of("ok", true);
        });
        long t0 = System.currentTimeMillis();
        dispatcher.dispatch(new JsonRpcRequest(JsonRpcMessage.VERSION, 1, "slow", null));
        dispatcher.dispatch(new JsonRpcRequest(JsonRpcMessage.VERSION, 2, "slow", null));
        for (int i = 0; i < 100 && outbox.size() < 2; i++) Thread.sleep(20);
        long elapsed = System.currentTimeMillis() - t0;
        assertEquals(2, outbox.size());
        assertEquals(2, spans.size(), "both handlers must have run");
        long[] a = spans.get(0);
        long[] b = spans.get(1);
        boolean overlap = a[0] < b[1] && b[0] < a[1];
        assertTrue(overlap,
                "the two handlers must overlap in time — they ran at " + Arrays.toString(a)
                        + " and " + Arrays.toString(b) + " (total " + elapsed + "ms)");
    }

    @Test
    void hasMethod_andMethodNames_reflectRegistration() {
        assertFalse(dispatcher.hasMethod("foo"));
        dispatcher.register("foo", (m, p) -> null);
        dispatcher.register("bar", (m, p) -> null);
        assertTrue(dispatcher.hasMethod("foo"));
        assertTrue(dispatcher.hasMethod("bar"));
        assertEquals(2, dispatcher.methodNames().size());
    }
}
