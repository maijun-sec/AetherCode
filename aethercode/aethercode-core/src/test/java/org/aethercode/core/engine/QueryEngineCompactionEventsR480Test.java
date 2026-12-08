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

package org.aethercode.core.engine;

import org.aethercode.core.app.AppState;
import org.aethercode.core.compact.CompactOutcome;
import org.aethercode.core.compact.Compactor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.providers.CompactSpec;
import org.aethercode.core.providers.ModelSpec;
import org.aethercode.core.providers.ProviderRegistry;
import org.aethercode.core.providers.ProviderSpec;
import org.aethercode.core.stream.StreamEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R480: the engine ANNOUNCES its compactions.
 *
 * <p>★ THE DEFECT THIS TEST WAS WRITTEN FOR ★ the engine compacts on
 * its own initiative -- the pre-flight run at the start of every turn --
 * and announced nothing.  The compact history therefore only ever held
 * the compactions somebody ASKED for over RPC, so the panel showed the
 * rare case and hid the common one.  ★ A history that cannot see the
 * automatic compactions is not a history of compactions.
 *
 * <p>★ THE CONTRACT PINNED HERE ★
 * <ol>
 *   <li>an attempt that reached the compactor is PUBLISHED, with what
 *       actually happened;</li>
 *   <li>an attempt that never reached it is NOT published -- the
 *       pre-flight runs on every turn, so publishing those would fill
 *       the history with skips until "the last compaction" was always
 *       a skip;</li>
 *   <li>a compactor that THROWS is published as a failure, not as a
 *       decline, and the exception still takes its usual course.</li>
 * </ol>
 */
class QueryEngineCompactionEventsR480Test {

    private static class RecordingCompactor implements Compactor {
        int callCount = 0;
        @Override public boolean shouldCompact(List<Message> m) { return true; }
        @Override public List<Message> compact(List<Message> m) {
            callCount++;
            return List.of(new Message(
                    "sum-" + callCount, Role.ASSISTANT,
                    List.of(new ContentBlock.TextBlock("summary of " + m.size() + " msgs")),
                    null, java.util.Map.of("kind", "summary-stub")));
        }
    }

    /** A compactor whose summariser blows up. */
    private static class ExplodingCompactor implements Compactor {
        @Override public boolean shouldCompact(List<Message> m) { return true; }
        @Override public List<Message> compact(List<Message> m) {
            throw new IllegalStateException("summariser exploded");
        }
    }

    private static ChatClient stubChat() {
        return new ChatClient() {
            @Override public Stream<StreamEvent> stream(List<Message> m, String sp,
                                                         List<org.aethercode.core.tool.Tool> tools) {
                return Stream.empty();
            }
            @Override public String modelId() { return "stub"; }
        };
    }

    /** One 200K model that does NOT declare a compactAt, so it
     *  inherits the tier default (40% of the window = 80K). */
    private static ProviderRegistry buildRegistry() {
        ProviderSpec only = new ProviderSpec(
                "test", "openai-compat", "https://example.com/v1",
                "TEST_R480_NO_KEY",
                "r480-model",
                List.of(new ModelSpec(
                        "r480-model",
                        0.0, 0.0,
                        200_000, 200_000, true,
                        new CompactSpec(
                                200_000,   // contextWindow
                                null,      // compactAt -- tier default
                                4,
                                "summary8"))),
                null);
        return new ProviderRegistry(List.of(only));
    }

    private QueryEngine buildEngine(Compactor comp, AppState appState) {
        org.aethercode.core.engine.PermissionPolicy allowAll =
                (tool, input, ctx) -> java.util.concurrent.CompletableFuture.completedFuture(
                        new org.aethercode.core.permission.PermissionResult.Allow(java.util.Map.of()));
        QueryEngine engine = new QueryEngine(
                appState, stubChat(),
                allowAll, "system",
                msg -> {},
                new MetricsCollector(),
                null,
                null,
                comp,
                null);
        engine.setCompactRegistry(buildRegistry(), "test", "r480-model");
        return engine;
    }

    private static Message textOf(String body) {
        return new Message(
                "msg-" + System.nanoTime(),
                Role.USER,
                List.of(new ContentBlock.TextBlock(body)),
                null,
                java.util.Map.of());
    }

    private static void pumpTranscript(AppState appState, long targetChars) {
        long current = 0;
        String body = "x".repeat(1024);
        while (current < targetChars) {
            appState.appendMessage(textOf(body));
            current += 1024;
        }
    }

    private static AppState newState() {
        return new AppState("r480-test-" + System.nanoTime(), java.nio.file.Path.of("."));
    }

    @Test
    void theAutomaticCompactionIsPublished() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        AtomicReference<CompactOutcome> published = new AtomicReference<>();
        engine.setOnCompaction(published::set);

        // 360K chars ~ 90K tokens, past the 80K gate.
        pumpTranscript(st, 360_000);
        engine.runPreFlightCompact();

        assertTrue(comp.callCount >= 1, "the compactor must have run");
        CompactOutcome out = published.get();
        assertNotNull(out,
                "★ the AUTOMATIC compaction must be announced -- before R480 the "
                        + "history only ever held the compactions somebody asked for "
                        + "over RPC");
        assertTrue(out.compacted(), "the outcome says what happened: compacted");
        assertEquals(CompactOutcome.REASON_OK, out.reason());
        assertTrue(out.beforeMessages() > 0, "the outcome carries the real numbers");
    }

    @Test
    void aBelowBandAttemptPublishesNothing() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        AtomicReference<CompactOutcome> published = new AtomicReference<>();
        engine.setOnCompaction(published::set);

        // 4K chars, well below the 80K gate.
        pumpTranscript(st, 4_000);
        engine.runPreFlightCompact();

        assertEquals(0, comp.callCount, "the compactor must not run");
        assertNull(published.get(),
                "★ an attempt that never reached the compactor is NOT an event -- "
                        + "the pre-flight runs on every turn, so publishing those "
                        + "would fill the history with skips");
    }

    @Test
    void aCompactorThatThrowsIsPublishedAsFailed() {
        AppState st = newState();
        QueryEngine engine = buildEngine(new ExplodingCompactor(), st);
        AtomicReference<CompactOutcome> published = new AtomicReference<>();
        engine.setOnCompaction(published::set);

        pumpTranscript(st, 360_000);
        assertThrows(RuntimeException.class, engine::runPreFlightCompact,
                "★ the exception still takes its usual course (the pre-flight "
                        + "catches it so a turn never dies of it)");

        CompactOutcome out = published.get();
        assertNotNull(out, "★ a compaction that blew up is an EVENT");
        assertEquals(CompactOutcome.REASON_FAILED, out.reason(),
                "★ a failure is not a decline -- the two are different facts");
        assertTrue(!out.compacted(), "the transcript was not replaced");
    }

    @Test
    void aBrokenSubscriberNeverBreaksTheTurn() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        engine.setOnCompaction(out -> { throw new IllegalStateException("subscriber exploded"); });

        pumpTranscript(st, 360_000);
        engine.runPreFlightCompact();

        assertTrue(comp.callCount >= 1,
                "★ a subscriber that throws must not stop the compaction -- the "
                        + "transcript work already happened");
    }
}
