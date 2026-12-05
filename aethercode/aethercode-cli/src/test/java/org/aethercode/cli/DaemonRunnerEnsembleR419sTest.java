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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.orchestration.multiagent.EnsembleRpc;
import org.aethercode.protocol.jsonrpc.JsonRpcCodec;
import org.aethercode.protocol.jsonrpc.JsonRpcMessage;
import org.aethercode.protocol.jsonrpc.JsonRpcRequest;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.server.JsonRpcServer;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R419s (B9): the ensemble must be reachable through the daemon's own
 * wire.
 *
 * <p>★ WHAT THIS IS ★ a wire-level smoke test: the daemon registers
 * {@code ensemble/run} next to the engine's own methods, and a real
 * JSON-RPC request goes through the dispatcher and comes back with an
 * answer. A future refactor that drops the registration, renames the
 * method, or breaks the hand-off turns this red.
 *
 * <p>★ WHY IT IS NOT A UNIT TEST ★ the point is the WIRING — the same
 * wiring {@code DaemonRunner} builds (see the paper-compat E2E test for
 * the same shape).
 */
class DaemonRunnerEnsembleR419sTest {

    private JsonRpcServer.TestRig rig;
    private JsonRpcCodec codec;

    @BeforeEach
    void setUp(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        rig = JsonRpcServer.forTest();
        codec = new JsonRpcCodec();

        // ★ THE SAME WIRING THE DAEMON BUILDS ★
        //   1. AetherCodeMethods (the engine's own RPCs)
        //   2. EnsembleRpc (the multi-agent ensemble)
        AetherCodeMethods methods = new AetherCodeMethods(engine, (SessionManager) null, n -> {});
        methods.registerAll(rig.server.dispatcher());
        new EnsembleRpc(sessionId -> fakeModel()).register(rig.server.dispatcher());

        new Thread(() -> {
            try { rig.server.run(); } catch (Exception ignore) { }
        }, "ensemble-e2e-rpc-server").start();
    }

    @AfterEach
    void tearDown() {
        if (rig != null) rig.close();
    }

    /** a model that answers by the member's role */
    private static ChatClient fakeModel() {
        return new ChatClient() {
            @Override public String modelId() { return "fake"; }
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                              List<Tool> tools) {
                String answer = "role-a".equals(systemPrompt) ? "ANSWER A" : "ANSWER B";
                return Stream.of(
                        new StreamEvent.TextDelta(answer),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> send(String method, Object params) throws Exception {
        JsonRpcRequest req = new JsonRpcRequest(
                JsonRpcMessage.VERSION, 1, method, params);
        String json = codec.encode(req);
        rig.peerOut.write(json.getBytes(StandardCharsets.UTF_8));
        rig.peerOut.write('\n');
        rig.peerOut.flush();
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            JsonRpcMessage msg = rig.responseInbox.poll(50, TimeUnit.MILLISECONDS);
            if (msg instanceof JsonRpcResponse r) {
                // ★ A REFUSAL IS A RESULT, NOT A TRANSPORT ERROR ★ one
                // member is refused with {ok:false, reason:...} — the
                // JSON-RPC envelope stays healthy either way.
                assertNull(r.error(), "the RPC must not error: " + r);
                return (Map<String, Object>) r.result();
            }
        }
        throw new IllegalStateException("no response within 5s for " + method);
    }

    @Test
    void theEnsembleAnswersOverTheWire() throws Exception {
        Map<String, Object> res = send("ensemble/run", Map.of(
                "prompt", "what now?",
                "agents", List.of(
                        Map.of("name", "a", "systemPrompt", "role-a"),
                        Map.of("name", "b", "systemPrompt", "role-b")),
                "strategy", "vote"));

        assertEquals(true, res.get("ok"), "the ensemble must run: " + res);
        assertNotNull(res.get("winner"), "the report must carry a winner: " + res);
        List<?> agents = (List<?>) res.get("agents");
        assertNotNull(agents, "the report must carry the members: " + res);
        assertEquals(2, agents.size(), "both members must be in the report: " + res);
    }

    @Test
    void aBadRequestIsRefusedOverTheWire() throws Exception {
        Map<String, Object> res = send("ensemble/run", Map.of(
                "prompt", "what now?",
                "agents", List.of(Map.of("name", "solo", "systemPrompt", "role-a"))));

        assertEquals(false, res.get("ok"),
                "one member is not an ensemble — and the wire must say so: " + res);
        assertNotNull(res.get("reason"), "a refusal must carry a reason: " + res);
    }
}
