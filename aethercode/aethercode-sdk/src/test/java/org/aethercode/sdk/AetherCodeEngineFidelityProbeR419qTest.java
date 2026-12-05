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

package org.aethercode.sdk;

import org.aethercode.core.compact.SnapshotStore;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419q (B6): a stored compaction can be MEASURED, end to end.
 *
 * <p>★ WHY THIS IS AT THE SDK LEVEL ★ the probe needs three things
 * at once — the pre-compaction history, the summary that replaced
 * it, and a model to reconstruct from that summary. Only the engine
 * has all three: the history and the summary live in the snapshot
 * store, the model in the chat client.
 *
 * <p>★ WHAT IT PROVES ★ the number is not decoration: a summary
 * that really carried the content scores 1.0, and the measurement
 * lands in the metrics snapshot — the first level-two gauge next to
 * the level-one counters.
 */
class AetherCodeEngineFidelityProbeR419qTest {

    @TempDir Path root;

    /** a chat client that answers with a fixed reconstruction. */
    private static ChatClient returning(String text) {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                return java.util.stream.Stream.of(
                        new StreamEvent.TextDelta(text),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
            @Override public String modelId() { return "fake"; }
        };
    }

    private AetherCodeEngine engineWith(String reconstruction) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(root)
                .tools(List.of())
                .build();
        engine.setChatClient(returning(reconstruction));
        return engine;
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aStoredCompactionCanBeProbedAndScored() {
        AetherCodeEngine engine = engineWith("[BLOCK 1] alpha beta\n[BLOCK 2] gamma delta");
        SnapshotStore store = new SnapshotStore(root.resolve("snapshots"));
        engine.setSnapshotStore(store);
        List<Message> msgs = List.of(
                Message.userText("alpha beta"),
                Message.assistantText("gamma delta"));
        store.saveForSession("s1", msgs.size(), "the summary", msgs);

        Map<String, Object> r = engine.probeCompactionFidelity("s1", 0, 2, 42L);

        assertThat(r.get("ran")).isEqualTo(Boolean.TRUE);
        assertThat((Double) r.get("score")).isEqualTo(1.0);
        assertThat(r.get("sessionId")).isEqualTo("s1");
        assertThat((Long) r.get("compactionIndex")).isEqualTo(0L);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void theMeasurementLandsInTheMetrics() {
        AetherCodeEngine engine = engineWith("alpha beta\ngamma delta");
        SnapshotStore store = new SnapshotStore(root.resolve("snapshots"));
        engine.setSnapshotStore(store);
        List<Message> msgs = List.of(
                Message.userText("alpha beta"),
                Message.assistantText("gamma delta"));
        store.saveForSession("s1", msgs.size(), "the summary", msgs);

        engine.probeCompactionFidelity("s1", 0, 2, 42L);

        assertThat(engine.metrics().fidelityProbes()).isEqualTo(1L);
        assertThat(engine.metrics().lastFidelityScore()).isEqualTo(1.0);
        assertThat(engine.metrics().snapshot())
                .containsEntry("fidelityProbes", 1L)
                .containsEntry("lastFidelityScore", 1.0);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void aSummaryThatCarriedNothingScoresZero() {
        AetherCodeEngine engine = engineWith("[BLOCK 1] UNKNOWN\n[BLOCK 2] UNKNOWN");
        SnapshotStore store = new SnapshotStore(root.resolve("snapshots"));
        engine.setSnapshotStore(store);
        List<Message> msgs = List.of(
                Message.userText("alpha beta"),
                Message.assistantText("gamma delta"));
        store.saveForSession("s1", msgs.size(), "a summary that kept nothing", msgs);

        Map<String, Object> r = engine.probeCompactionFidelity("s1", 0, 2, 42L);

        assertThat(r.get("ran")).isEqualTo(Boolean.TRUE);
        assertThat((Double) r.get("score")).isEqualTo(0.0);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void withoutASnapshotStoreTheProbeSaysSoInsteadOfGuessing() {
        AetherCodeEngine engine = engineWith("x");
        Map<String, Object> r = engine.probeCompactionFidelity("s1", 0, 2, 42L);
        assertThat(r.get("ran")).isEqualTo(Boolean.FALSE);
        assertThat(String.valueOf(r.get("error"))).contains("snapshot store");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void anUnknownSnapshotIsNamedInTheError() {
        AetherCodeEngine engine = engineWith("x");
        SnapshotStore store = new SnapshotStore(root.resolve("snapshots"));
        engine.setSnapshotStore(store);
        Map<String, Object> r = engine.probeCompactionFidelity("nope", 7, 2, 42L);
        assertThat(r.get("ran")).isEqualTo(Boolean.FALSE);
        assertThat(String.valueOf(r.get("error"))).contains("no snapshot");
    }
}
