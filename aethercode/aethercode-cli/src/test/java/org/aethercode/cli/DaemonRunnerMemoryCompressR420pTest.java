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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.ProjectMemoryStore;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420p — the stdio wiring of the memory-side compressor reaches the model.
 *
 * <h2>★ WHY THIS FILE EXISTS ★</h2>
 * <p>Two wirings build the memory store's compressor: the daemon's stdio
 * path ({@code DaemonRunner.buildMemoryStore}) and the RPC layer
 * ({@code AetherCodeMethods.compressorChatClient}). The RPC layer is
 * covered by its own test; this one covers the daemon path — which is the
 * path the TUI drives.
 *
 * <p>★ AND THAT PATH HAD NO RESOLVER AT ALL ★ only the HTTP+WS daemon
 * installed a chat client resolver, so on the stdio daemon the compressor's
 * one-shot call had nowhere to go — the tag-only
 * {@code "[compressed: N entries]"} line was the only reachable outcome,
 * forever. A fix that lands on one path only is a half-wired fix: the
 * symptom (「压缩的保真度恒为 0」) survives on the other path.
 *
 * <h2>★ THE NEGATIVE PATH IS PINNED TOO ★</h2>
 * <p>With no resolver the fallback must still be the tag-only line — the
 * deliberate negative path is not a bug to be cleaned up.
 */
class DaemonRunnerMemoryCompressR420pTest {

    private static final String MODEL_SUMMARY = "模型写的摘要";
    /** buildMemoryStore's production defaults: compress over 20 entries, keep 5. */
    private static final int THRESHOLD = 20;

    @TempDir Path tmp;

    /** A client that answers with a fixed sentence. */
    private static final class AnsweringClient implements ChatClient {
        private final AtomicInteger calls;

        AnsweringClient(AtomicInteger calls) {
            this.calls = calls;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages,
                                          String systemPrompt,
                                          List<Tool> tools) {
            calls.incrementAndGet();
            return Stream.of(new StreamEvent.TextDelta(MODEL_SUMMARY),
                    new StreamEvent.RunEnd("stop", List.of()));
        }

        @Override
        public String modelId() {
            return "scripted";
        }
    }

    private AetherCodeMethods methodsWithoutResolver() {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(tmp)
                .sessionId("s1")
                .model("scripted")
                .build();
        return new AetherCodeMethods(engine, n -> { });
    }

    private Path projectMemoryFile(Path cwd) {
        return cwd.resolve(".aethercode")
                .resolve("agent-memory")
                .resolve("default")
                .resolve(ProjectMemoryStore.FILENAME);
    }

    @Test
    void theDaemonPathReallyAsksTheModel() throws Exception {
        AetherCodeMethods methods = methodsWithoutResolver();
        AtomicInteger calls = new AtomicInteger();
        methods.setChatClientResolver(providerModel -> new AnsweringClient(calls));

        LayeredMemoryStore store =
                DaemonRunner.buildMemoryStore(methods, tmp.resolve("base"));
        try {
            Path cwd = tmp.resolve("proj");
            Files.createDirectories(cwd);
            for (int i = 0; i <= THRESHOLD; i++) {
                store.appendSessionChange(cwd.toString(), "s1", "变更 " + i);
            }

            assertThat(calls.get())
                    .as("★ the model was actually asked")
                    .isGreaterThanOrEqualTo(1);
            assertThat(Files.readString(projectMemoryFile(cwd)))
                    .as("★ and its answer is what landed in the change log")
                    .contains(MODEL_SUMMARY)
                    .as("★ not the tag-only line")
                    .doesNotContain("[compressed:");
        } finally {
            store.sessionStore().close();
        }
    }

    @Test
    void withoutAResolverItFallsBackToTheTagOnlyLine() throws Exception {
        AetherCodeMethods methods = methodsWithoutResolver();

        LayeredMemoryStore store =
                DaemonRunner.buildMemoryStore(methods, tmp.resolve("base"));
        try {
            Path cwd = tmp.resolve("proj");
            Files.createDirectories(cwd);
            for (int i = 0; i <= THRESHOLD; i++) {
                store.appendSessionChange(cwd.toString(), "s1", "变更 " + i);
            }

            assertThat(Files.readString(projectMemoryFile(cwd)))
                    .as("★ no resolver ⇒ the tag-only fallback, and it must stay")
                    .contains("[compressed:");
        } finally {
            store.sessionStore().close();
        }
    }
}
