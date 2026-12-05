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

import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419q (B6): {@code compact/probe} — the RPC that MEASURES a
 * compression instead of counting it.
 *
 * <p>★ WHY A METHOD AND NOT A FLAG ★ the automatic measurement is
 * opt-in (it spends a model call), but the ability to ask "was that
 * summary faithful?" must not be behind a flag: it is the question
 * the whole compression pipeline was never able to answer.
 *
 * <p>★ AND WHY THE ERROR SHAPE MATTERS ★ a probe that cannot run
 * says WHY. It does not answer "score 0" — a zero is a real
 * measurement (the summary kept nothing), and a missing measurement
 * must not look like one.
 */
class CompactMethodsProbeR419qTest {

    @Test
    void theMethodIsRegisteredOnTheDispatcher() {
        CompactMethods cm = new CompactMethods();
        JsonRpcDispatcher dispatcher = new JsonRpcDispatcher(msg -> { /* drop */ });
        cm.registerAll(dispatcher);
        assertTrue(dispatcher.hasMethod(CompactMethods.METHOD_PROBE),
                "compact/probe must be dispatchable — an unregistered method answers "
                + "-32601 on every daemon");
    }

    @Test
    void withoutARunnerItSaysItIsNotConfigured() {
        CompactMethods cm = new CompactMethods();
        Map<String, Object> r = cm.probe(Map.of(
                "sessionId", "s1", "compactionIndex", 0));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertEquals(Boolean.FALSE, r.get("ran"));
        assertTrue(String.valueOf(r.get("error")).contains("not configured"));
    }

    @Test
    void theRunnerReachesTheProbeWithTheParameters() {
        CompactMethods cm = new CompactMethods();
        AtomicReference<String> session = new AtomicReference<>();
        AtomicReference<Long> index = new AtomicReference<>();
        AtomicReference<Integer> blocks = new AtomicReference<>();
        AtomicReference<Long> seed = new AtomicReference<>();
        cm.setFidelityProbeRunner((sid, idx, bl, sd) -> {
            session.set(sid);
            index.set(idx);
            blocks.set(bl);
            seed.set(sd);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ran", true);
            m.put("score", 0.75);
            m.put("precision", 0.8);
            m.put("recall", 0.7);
            return m;
        });

        Map<String, Object> r = cm.probe(Map.of(
                "sessionId", "s1", "compactionIndex", 3,
                "blocks", 5, "seed", 99L));

        assertEquals("s1", session.get());
        assertEquals(3L, index.get());
        assertEquals(5, blocks.get());
        assertEquals(99L, seed.get());
        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals(Boolean.TRUE, r.get("ran"));
        assertEquals(0.75, r.get("score"));
    }

    @Test
    void aMissingSessionIdIsAReasonNotACrash() {
        CompactMethods cm = new CompactMethods();
        cm.setFidelityProbeRunner((sid, idx, bl, sd) -> Map.of("ran", true, "score", 1.0));
        Map<String, Object> r = cm.probe(Map.of("compactionIndex", 0));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertTrue(String.valueOf(r.get("error")).contains("sessionId"));
    }

    @Test
    void aMissingCompactionIndexIsAReasonNotACrash() {
        CompactMethods cm = new CompactMethods();
        cm.setFidelityProbeRunner((sid, idx, bl, sd) -> Map.of("ran", true, "score", 1.0));
        Map<String, Object> r = cm.probe(Map.of("sessionId", "s1"));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertTrue(String.valueOf(r.get("error")).contains("compactionIndex"));
    }

    @Test
    void aFailingRunnerIsReportedNotSwallowed() {
        CompactMethods cm = new CompactMethods();
        cm.setFidelityProbeRunner((sid, idx, bl, sd) -> {
            throw new IllegalStateException("provider down");
        });
        Map<String, Object> r = cm.probe(Map.of("sessionId", "s1", "compactionIndex", 0));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertTrue(String.valueOf(r.get("error")).contains("provider down"));
    }

    @Test
    void theMethodIsTaggedAsAWrite() {
        // It spends a model call — a renderer's "show me the writes"
        // filter must find it.
        String[] tags = AetherCodeMethods.METHOD_TAGS.get("compact/probe");
        assertNotNull(tags, "every wired RPC must appear in METHOD_TAGS");
        assertTrue(java.util.Arrays.asList(tags).contains(AetherCodeMethods.TAG_WRITE));
        assertFalse(java.util.Arrays.asList(tags).contains(AetherCodeMethods.TAG_READ),
                "a write must not carry the read tag");
    }
}
