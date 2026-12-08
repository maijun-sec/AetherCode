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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R486 — the RUN FRAME carries the whole verdict, including the PIN.
 *
 * <h2>★ WHY THIS IS AT THE SDK LEVEL ★</h2>
 * <p>The frame is built in {@code QueryEngine}, and the pin lives on the
 * session's {@code AppState}. A client that wants to say "this turn ran as
 * X, and you pinned it" needs both facts in ONE place — a frame that
 * carries only the resolved profile forces the client to ask a second
 * question, and a client that answers it from its own memory (the
 * desktop's lock icon) is a client that lies after a reload.
 *
 * <h2>★ THE PIN IS NOT THE PROFILE ★</h2>
 * <p>These are two questions: "which profile governed this turn" and "did
 * the user pin it". The second one is the one a renderer cannot derive:
 * the resolved profile is what the classifier chose <em>or</em> what the
 * user pinned, and the two are indistinguishable from the profile alone.
 */
class AetherCodeEngineVerdictOverrideR486Test {

    @TempDir Path root;

    private static ChatClient stub() {
        return new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                return java.util.stream.Stream.of(
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("done"))));
            }
            @Override public String modelId() { return "m"; }
        };
    }

    private static Tool tool(String name) {
        return new Tool() {
            @Override public String name() { return name; }
            @Override public String description() { return "the " + name + " tool"; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
            }
            @Override public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(ToolResult.of("ok"));
            }
        };
    }

    private AetherCodeEngine engine() {
        AetherCodeEngine e = new AetherCodeEngine.Builder()
                .cwd(root.resolve("work"))
                .tools(List.of(tool("file_read"), tool("file_write")))
                .sessionId("s1")
                .build();
        e.setChatClient(stub());
        return e;
    }

    /** The engine's own RunStart — the first one the query yields. */
    private static StreamEvent.RunStart firstRunStart(AetherCodeEngine e, String prompt) {
        List<StreamEvent.RunStart> starts = new ArrayList<>();
        e.query(prompt).forEach(ev -> {
            if (ev instanceof StreamEvent.RunStart rs) starts.add(rs);
        });
        assertThat(starts)
                .as("the query must yield a run_start frame")
                .isNotEmpty();
        return starts.get(0);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void theRunStartCarriesThePin() {
        AetherCodeEngine e = engine();
        e.appState().profileOverride("researcher");

        StreamEvent.RunStart rs = firstRunStart(e, "实现一个 LRU 缓存");

        assertThat(rs.profileOverride())
                .as("the frame must say whether the profile was pinned -- a renderer cannot "
                        + "derive that from the resolved profile")
                .isEqualTo("researcher");
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void theRunStartCarriesNoPinWhenTheClassifierDecides() {
        AetherCodeEngine e = engine();

        StreamEvent.RunStart rs = firstRunStart(e, "实现一个 LRU 缓存");

        assertThat(rs.profileOverride())
                .as("no pin means null -- not an empty string, not the profile's name")
                .isNull();
        assertThat(rs.intent())
                .as("the rest of the verdict still travels")
                .isNotNull();
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void theFrameAgreesWithThePublishedVerdict() {
        AetherCodeEngine e = engine();

        StreamEvent.RunStart rs = firstRunStart(e, "实现一个 LRU 缓存");

        var intent = e.appState().activeIntent();
        var profile = e.appState().activeProfile();
        assertThat(intent).isNotNull();
        assertThat(profile).isNotNull();
        // ★ THE FRAME AND THE SESSION MUST AGREE ★ they are the same
        // facts on two surfaces; if they drift, a client that reads one
        // of them describes a turn the other one contradicts.
        assertThat(rs.intent()).isEqualTo(intent.token());
        assertThat(rs.intentLabel()).isEqualTo(intent.label());
        assertThat(rs.intentReason()).isEqualTo(intent.reason());
        assertThat(rs.profile()).isEqualTo(profile.name());
        assertThat(rs.profileLabel()).isEqualTo(profile.label());
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void thePinIsReadAtTheMomentTheRunStarts() {
        AetherCodeEngine e = engine();

        // no pin yet -- the frame says so
        StreamEvent.RunStart first = firstRunStart(e, "实现一个 LRU 缓存");
        assertThat(first.profileOverride()).isNull();

        // the user pins afterwards -- the NEXT frame says so
        e.appState().profileOverride("analyst");
        StreamEvent.RunStart second = firstRunStart(e, "实现一个 LRU 缓存");
        assertThat(second.profileOverride())
                .as("the pin travels per run, not once per session")
                .isEqualTo("analyst");
    }
}
