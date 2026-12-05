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

package org.aethercode.protocol.methods;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.aethercode.protocol.jsonrpc.JsonRpcResponse;
import org.aethercode.protocol.server.JsonRpcServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R419r (A9): the restore REPORT on the wire.
 *
 * <p>★ WHAT THE WIRE MUST SAY ★ The question behind a restore is "how
 * many files did you NOT put back?" — so the wire's {@code skipped} is
 * every path the restore left alone, and {@code skippedCount} is that
 * number. {@code links} carries the reason for the ones that were
 * links: which path, and what kind.
 *
 * <p>★ WHY THE COUNT IS ITS OWN FIELD ★ A renderer that sums the
 * {@code skipped} LIST is fine — but a renderer that wants to show
 * "skipped N files" without walking the list needs the number, and
 * the number is the one thing the restore must not fudge.
 *
 * <p>★ THE PLATFORM LIMIT ★ Whether a LINK actually shows up here
 * depends on the platform (Windows lets an unprivileged process create
 * a symbolic link only with Developer Mode on, and its JDK cannot
 * report a hard link's count at all). So this gate holds the SHAPE —
 * the fields are there and the count agrees with the list — and the
 * link behaviour itself is pinned in the core module, where the
 * store's probe can be injected.
 */
class AetherCodeMethodsCheckpointLinksR419rTest {

    @TempDir Path root;

    private JsonRpcServer.TestRig rig;
    private org.aethercode.sdk.AetherCodeEngine engine;

    @BeforeEach
    void wire() {
        rig = JsonRpcServer.forTest();
        rig.start();
        Path cwd = root.toAbsolutePath();
        engine = new org.aethercode.sdk.AetherCodeEngine.Builder()
                .cwd(cwd)
                .agentsDir(cwd)
                .tools(List.of())
                .build();
        AetherCodeMethods methods = new AetherCodeMethods(engine, n -> {});
        methods.registerAll(rig.server.dispatcher());
    }

    @AfterEach
    void teardown() {
        rig.close();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    private static Message wroteFile(String path) {
        return new Message(
                "wrote-" + path,
                Role.ASSISTANT,
                List.of(new ContentBlock.ToolUseBlock(
                        "tu-" + path, "file_write", Map.of("file_path", path))),
                null,
                Map.of());
    }

    private JsonRpcResponse sendRpc(String method, Map<String, Object> params) {
        try {
            int id = (int) (System.nanoTime() & 0xFFFF);
            rig.send(new org.aethercode.protocol.jsonrpc.JsonRpcRequest(
                    org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION, id, method, params));
            org.aethercode.protocol.jsonrpc.JsonRpcMessage reply = rig.receiveResponse(5_000);
            assertNotNull(reply, "no response within 5s for " + method);
            return (JsonRpcResponse) reply;
        } catch (Exception e) {
            throw new IllegalStateException("RPC " + method + " failed: " + e.getMessage(), e);
        }
    }

    @Test
    void theRestoreWireCarriesTheLinkFields() throws Exception {
        Path f = root.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);
        engine.appState().appendMessage(Message.userText("turn one"));
        engine.appState().appendMessage(wroteFile(f.toString()));
        engine.appState().appendMessage(Message.assistantText("a reply"));

        var cp = engine.saveCodeCheckpoint(0, "turn one");
        Files.writeString(f, "MODIFIED", StandardCharsets.UTF_8);

        JsonRpcResponse r = sendRpc("checkpoints/restore",
                Map.of("id", cp.id(), "scope", "code"));
        assertNull(r.error(), "restore must not error: " + r);
        Map<String, Object> res = castMap(r.result());
        assertEquals(true, res.get("ok"), "expected ok:true, got " + res);

        // ★ THE FIELDS ARE THERE ★ a client that asks "what did you not
        // put back?" must not have to guess from the absence of a key.
        assertTrue(res.containsKey("links"),
                "the wire must carry the links list: " + res);
        assertTrue(res.containsKey("skippedCount"),
                "the wire must carry the skip count: " + res);

        List<?> links = (List<?>) res.get("links");
        assertNotNull(links, "links must be a list: " + res);
        List<?> skipped = (List<?>) res.get("skipped");
        assertNotNull(skipped, "skipped must be a list: " + res);

        // ★ THE COUNT AGREES WITH THE LIST ★
        assertEquals(skipped.size(), ((Number) res.get("skippedCount")).intValue(),
                "the count and the list must be the same fact: " + res);

        // ★ AND THE LINKS ARE A SUBSET OF THE SKIPPED ★ a link is
        // skipped — it is not a third bucket the user has to know about.
        for (Object l : links) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) l;
            assertNotNull(m.get("name"), "a link must carry its name: " + l);
            assertNotNull(m.get("kind"), "a link must carry its kind: " + l);
            assertTrue(skipped.contains(m.get("name")),
                    "a link must also appear in the skipped list: " + res);
        }
    }
}
