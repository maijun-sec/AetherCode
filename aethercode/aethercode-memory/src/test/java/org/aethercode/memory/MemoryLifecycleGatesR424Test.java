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

package org.aethercode.memory;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R424 -- the memory layer's two remaining "the comment promised more than
 * the code did" holes, both named by the downstream's memory article
 * (Tier 3's "每 session 一次" gate and the decay's "按条目数节流"), and both
 * recorded in {@code docs/R418-the-tool-call-name-reaches-the-memory-layer.md}
 * as the two that were left of five.
 *
 * <p>★ WHAT THE GATES ASSERT ★ not "the knob exists" but the BEHAVIOUR the
 * comment promised:
 * <ul>
 *   <li>Tier 3: two qualifying queries in ONE session ⇒ exactly ONE model
 *       call. The instrument is the call count on a fake client, not a
 *       counter field (the counters can be right while the calls are
 *       wrong).</li>
 *   <li>Tier 4: a store with five forgettable items and a budget of two ⇒
 *       exactly two are forgotten in that pass, and the next pass picks the
 *       rest up (a throttle that starves is a different defect).</li>
 * </ul>
 */
class MemoryLifecycleGatesR424Test {

    private static final Instant OLD = Instant.now().minus(400, ChronoUnit.DAYS);

    // ------------------------------------------------------------------
    // Tier 3: at most one LLM call per session
    // ------------------------------------------------------------------

    /** a client that counts the calls and answers with one text delta. */
    private static ChatClient countingClient(AtomicInteger calls, String answer) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                calls.incrementAndGet();
                return java.util.stream.Stream.of(new StreamEvent.TextDelta(answer));
            }

            @Override
            public String modelId() { return "r424-fake"; }
        };
    }

    /** a client that counts the calls and throws on every one. */
    private static ChatClient failingClient(AtomicInteger calls) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                calls.incrementAndGet();
                throw new IllegalStateException("R424: the provider is down");
            }

            @Override
            public String modelId() { return "r424-fake"; }
        };
    }

    /** a transcript that trips the strategy heuristic AND is long enough. */
    private static List<Message> strategyTranscript() {
        return List.of(
                Message.userText("remember: always sort the file list by name"),
                Message.assistantText("Understood — from now on I will sort by name first."));
    }

    private static MemoryLifecycle lifecycle(LayeredMemoryStore store, String ownId) {
        return new MemoryLifecycle(
                ownId, "test-agent", store,
                ForgettingPolicy.defaults(), null,
                MemoryLifecycle.Config.defaults());
    }

    @Test
    void twoQualifyingQueriesInOneSession_makeOneModelCall(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = lifecycle(store, "daemon-lifecycle-id");
            lc.setActiveSessionId("sess-A");
            AtomicInteger calls = new AtomicInteger();
            lc.setStrategyChatClient(countingClient(calls, "always sort by name"));

            lc.onQueryStart("q1");
            lc.onQueryEnd(true, strategyTranscript(), null);
            lc.onQueryStart("q2");
            lc.onQueryEnd(true, strategyTranscript(), null);

            assertEquals(1, calls.get(),
                    "★ the promise is ONE LLM call per session — two qualifying "
                    + "queries in the same session must not make two calls");
        } finally {
            close(store);
        }
    }

    @Test
    void anotherSession_getsItsOwnCall(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = lifecycle(store, "daemon-lifecycle-id");
            AtomicInteger calls = new AtomicInteger();
            lc.setStrategyChatClient(countingClient(calls, "always sort by name"));

            lc.setActiveSessionId("sess-A");
            lc.onQueryStart("q1");
            lc.onQueryEnd(true, strategyTranscript(), null);

            lc.setActiveSessionId("sess-B");
            lc.onQueryStart("q2");
            lc.onQueryEnd(true, strategyTranscript(), null);

            assertEquals(2, calls.get(),
                    "★ the budget is per SESSION, not per daemon — the lifecycle is a "
                    + "daemon-scoped singleton, so keying on its own id would starve "
                    + "every session after the first");
        } finally {
            close(store);
        }
    }

    @Test
    void aFailingCall_stillSpendsTheBudget(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = lifecycle(store, "daemon-lifecycle-id");
            lc.setActiveSessionId("sess-A");
            AtomicInteger calls = new AtomicInteger();
            lc.setStrategyChatClient(failingClient(calls));

            lc.onQueryStart("q1");
            lc.onQueryEnd(true, strategyTranscript(), null);
            lc.onQueryStart("q2");
            lc.onQueryEnd(true, strategyTranscript(), null);

            assertEquals(1, calls.get(),
                    "★ the budget is spent by the CALL — a failing provider must not "
                    + "be retried forever inside one session");
        } finally {
            close(store);
        }
    }

    @Test
    void aTranscriptTooShortToLearnFrom_doesNotSpendTheBudget(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = lifecycle(store, "daemon-lifecycle-id");
            lc.setActiveSessionId("sess-A");
            AtomicInteger calls = new AtomicInteger();
            lc.setStrategyChatClient(countingClient(calls, "always sort by name"));

            // "always" trips the heuristic, but the conversation is too
            // short to distil from ⇒ no call ⇒ no budget spent.
            lc.onQueryStart("q1");
            lc.onQueryEnd(true, List.of(Message.userText("always")), null);
            assertEquals(0, calls.get(), "a too-short conversation makes no call");

            lc.onQueryStart("q2");
            lc.onQueryEnd(true, strategyTranscript(), null);
            assertEquals(1, calls.get(),
                    "★ a turn that never called the model must not have spent the "
                    + "session's one call");
        } finally {
            close(store);
        }
    }

    @Test
    void withoutAnActiveSessionId_theLifecycleOwnIdIsTheBudgetKey(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = lifecycle(store, "lifecycle-own-id");
            AtomicInteger calls = new AtomicInteger();
            lc.setStrategyChatClient(countingClient(calls, "always sort by name"));

            lc.onQueryStart("q1");
            lc.onQueryEnd(true, strategyTranscript(), null);
            lc.onQueryStart("q2");
            lc.onQueryEnd(true, strategyTranscript(), null);

            assertEquals(1, calls.get(),
                    "the direct-lifecycle paths have no engine session ⇒ the "
                    + "lifecycle's own id is the budget key");
        } finally {
            close(store);
        }
    }

    // ------------------------------------------------------------------
    // Tier 4: the decay pass is throttled by item count
    // ------------------------------------------------------------------

    /** a store file with {@code n} forgettable items (old, never accessed). */
    private static FileBackedMemory storeWith(Path dir, int n) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) json.append(',');
            json.append("{\"id\":\"item-").append(i).append("\",\"content\":\"c-")
               .append(i).append("\",\"scope\":\"user\",\"tags\":[],")
               .append("\"createdAt\":\"").append(OLD).append("\",\"updatedAt\":\"").append(OLD).append("\",")
               .append("\"sensitivity\":\"INTERNAL\",\"accessCount\":0,")
               .append("\"lastAccessedAt\":\"").append(OLD).append("\"}");
        }
        json.append(']');
        Path file = dir.resolve("ENTRIES.json");
        Files.createDirectories(dir);
        Files.writeString(file, json.toString());
        return new FileBackedMemory(file);
    }

    @Test
    void anUncappedPass_forgetsEveryForgettableItem(@TempDir Path tmp) throws Exception {
        FileBackedMemory store = storeWith(tmp, 5);
        var report = ForgettingPolicy.defaults().runDecayPass(store, false, Instant.now());
        assertEquals(5, report.tombstoned(),
                "the control: without a cap the pass forgets all five");
        assertEquals(0, store.size());
    }

    @Test
    void theCap_boundsHowManyOnePassForgets(@TempDir Path tmp) throws Exception {
        FileBackedMemory store = storeWith(tmp, 5);
        var report = ForgettingPolicy.defaults()
                .runDecayPass(store, false, Instant.now(), 2);
        assertEquals(2, report.tombstoned(),
                "★ the pass may forget at most its budget");
        assertEquals(3, store.size(),
                "the three that did not fit are STILL THERE — they are not dropped");
    }

    @Test
    void theNextPass_picksUpTheRest(@TempDir Path tmp) throws Exception {
        FileBackedMemory store = storeWith(tmp, 5);
        ForgettingPolicy p = ForgettingPolicy.defaults();
        assertEquals(2, p.runDecayPass(store, false, Instant.now(), 2).tombstoned());
        assertEquals(2, p.runDecayPass(store, false, Instant.now(), 2).tombstoned());
        assertEquals(1, p.runDecayPass(store, false, Instant.now(), 2).tombstoned());
        assertEquals(0, store.size(),
                "★ a throttle that starves the rest is a different defect — every "
                + "item must still be forgotten eventually");
    }

    @Test
    void theCap_doesNotChangeWhichItemsQualify(@TempDir Path tmp) throws Exception {
        FileBackedMemory capped = storeWith(tmp.resolve("capped"), 5);
        FileBackedMemory plain = storeWith(tmp.resolve("plain"), 5);
        ForgettingPolicy p = ForgettingPolicy.defaults();

        p.runDecayPass(capped, false, Instant.now(), 2);
        p.runDecayPass(plain, false, Instant.now());

        List<String> cappedIds = new ArrayList<>();
        for (var it : capped.trashed()) cappedIds.add(it.id());
        List<String> plainIds = new ArrayList<>();
        for (var it : plain.trashed()) plainIds.add(it.id());

        assertEquals(2, cappedIds.size());
        assertEquals(5, plainIds.size());
        assertTrue(plainIds.containsAll(cappedIds),
                "★ the cap changes HOW MANY are forgotten, never WHICH ones qualify");
    }

    @Test
    void thePeriodicTask_actuallyReadsTheKnob(@TempDir Path tmp) throws Exception {
        // the knob used to be a constructor parameter that nothing read.
        // Write the USER-scope entries file before the store is touched,
        // so the lifecycle's first decay pass finds five forgettable items.
        Path dir = tmp.resolve("agent-memory").resolve(MemoryPaths.sanitize("test-agent"));
        storeWith(dir, 5);

        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = new MemoryLifecycle(
                    "lifecycle-own-id", "test-agent", store,
                    ForgettingPolicy.defaults(), null,
                    new MemoryLifecycle.Config(
                            true, 60_000L, 2, 2000, 1500, 1, true, true));
            lc.runPeriodicDecay();
            assertEquals(2, store.userStore().trashed().size(),
                    "★ decayMaxItems must REACH the decay pass — a constructor "
                    + "parameter nobody reads is not a throttle");
        } finally {
            close(store);
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static LayeredMemoryStore newStore(Path tmp) {
        return new LayeredMemoryStore(
                tmp, "test-agent",
                new SessionMemoryStore(tmp.resolve("sessions.db")),
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP),
                20, 5, true);
    }

    private static void close(LayeredMemoryStore store) {
        try { store.sessionStore().close(); } catch (Exception ignore) {}
    }
}
