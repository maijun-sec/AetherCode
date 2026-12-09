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

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R491 — THE VERDICT-LEVEL ANSWER IS ON THE WIRE, UNDER ONE NAME.
 *
 * <h2>★ THE GAP THIS CLASS EXISTS FOR ★</h2>
 *
 * <p>The register's row 147 said {@code Intent.isConfident()} and the
 * published REASON disagreed: the accessor claimed the whole verdict while
 * it measured one axis, and nothing in the product read it.
 *
 * <p>⇒ R491 split the question into two answers:
 *
 * <ul>
 *   <li>{@code hasDomainSignal()} — the DOMAIN axis's answer;</li>
 *   <li>{@code isRecognized()} — the VERDICT-level answer: "did EITHER
 *       axis recognise something?"</li>
 * </ul>
 *
 * <p>★ AND THE VERDICT-LEVEL ANSWER HAS TO REACH THE CLIENT ★ a client
 * cannot derive it: the LABEL is the DOMAIN axis's kind, and a turn the
 * CAPABILITY axis recognised while the domain axis did not still publishes
 * "未识别" — so a client reading only the label would report "nothing was
 * recognised" about a turn that holds the write channel.
 *
 * <h2>★ WHAT IS PINNED ★</h2>
 *
 * <ul>
 *   <li>★ <b>the bit travels on BOTH carriers</b> — the {@code run_start}
 *       frame and the polled {@code getState} — under the SAME key, so one
 *       reader reads both;</li>
 *   <li>★ <b>the two carriers agree</b> (the R486 shape: two answers, one
 *       vocabulary);</li>
 *   <li>★ <b>a capability-only turn says YES</b> while its label says
 *       "未识别" — the case the label cannot answer;</li>
 *   <li>★ <b>no verdict means NULL, not FALSE</b> — "there is no verdict"
 *       and "the verdict recognised nothing" are different answers, and a
 *       client that cannot tell them apart will report a wrong one.</li>
 * </ul>
 */
class AetherCodeMethodsVerdictR491Test {

    private static final class RecordingClient implements ChatClient {
        @Override
        public Stream<StreamEvent> stream(List<Message> m, String sp, List<Tool> tools) {
            return Stream.of(
                    new StreamEvent.RunStart("r1", "stub"),
                    new StreamEvent.TextDelta("ok"),
                    new StreamEvent.RunEnd("end_turn", List.of()));
        }
        @Override public String modelId() { return "stub"; }
    }

    private static final class Rig {
        final AetherCodeEngine engine;
        final AetherCodeMethods methods;
        final List<JsonRpcNotification> notifications = new CopyOnWriteArrayList<>();

        Rig(Path cwd) {
            engine = new AetherCodeEngine.Builder()
                    .cwd(cwd)
                    .tools(List.of(stubTool("file_read")))
                    .build();
            engine.setChatClient(new RecordingClient());
            methods = new AetherCodeMethods(engine, notifications::add);
        }
    }

    private static Tool stubTool(String name) {
        return org.aethercode.core.tool.Tools.build(new org.aethercode.core.tool.ToolDef(
                name, name, Map.of("type", "object", "properties", Map.of()),
                (input, ctx) -> java.util.concurrent.CompletableFuture.completedFuture(
                        Tool.ToolResult.of("ok"))));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    // ------------------------------------------------------------------
    // the bit travels on both carriers
    // ------------------------------------------------------------------

    @Test
    void thePolledStateCarriesTheVerdictLevelAnswer(@TempDir Path cwd) throws Exception {
        Rig rig = new Rig(cwd);
        awaitTurn(rig, "实现一个 LRU 缓存");

        Map<String, Object> state = asMap(rig.methods.getState(Map.of()));
        assertThat(state)
                .as("getState must carry the verdict-level answer")
                .containsKey("intentRecognized");
        assertThat(state.get("intentRecognized"))
                .as("a code-change turn was recognised by the domain axis")
                .isEqualTo(Boolean.TRUE);
    }

    @Test
    void theFrameCarriesTheVerdictLevelAnswer(@TempDir Path cwd) throws Exception {
        Rig rig = new Rig(cwd);
        awaitTurn(rig, "实现一个 LRU 缓存");

        Map<String, Object> runStart = awaitRunStart(rig);
        assertThat(runStart)
                .as("the run_start frame must carry the verdict-level answer")
                .containsKey("intentRecognized");
        assertThat(runStart.get("intentRecognized")).isEqualTo(Boolean.TRUE);
    }

    @Test
    void theFrameAndTheStateAgreeOnTheVerdictLevelAnswer(@TempDir Path cwd) throws Exception {
        // ★ ONE VOCABULARY, TWO CARRIERS ★ the R486 shape: a client parses
        // both answers with ONE reader, so the two must not drift.
        Rig rig = new Rig(cwd);
        awaitTurn(rig, "实现一个 LRU 缓存");

        Map<String, Object> runStart = awaitRunStart(rig);
        Map<String, Object> state = asMap(rig.methods.getState(Map.of()));
        assertThat(state.get("intentRecognized"))
                .as("the state and the frame must carry the SAME value")
                .isEqualTo(runStart.get("intentRecognized"));
    }

    // ------------------------------------------------------------------
    // the case the label cannot answer
    // ------------------------------------------------------------------

    @Test
    void aCapabilityOnlyTurnSaysYesWhileItsLabelSaysUnrecognised(@TempDir Path cwd)
            throws Exception {
        // ★ THE MEASURED CASE ★ the domain axis has no signal for this
        // turn, and the capability axis matched — so the LABEL says
        // "未识别" while the turn holds the write channel.  ⇒ ⇒ a client
        // that reads only the label would report "nothing was recognised".
        Rig rig = new Rig(cwd);
        awaitTurn(rig, "帮我写一份 X 的设计稿");

        Map<String, Object> state = asMap(rig.methods.getState(Map.of()));
        assertThat(state.get("intentLabel"))
                .as("the label is the DOMAIN axis's kind, and it is UNCERTAIN here")
                .isEqualTo("未识别");
        assertThat(state.get("intentRecognized"))
                .as("the CAPABILITY axis recognised this turn, so the verdict-level "
                        + "answer is YES")
                .isEqualTo(Boolean.TRUE);

        Map<String, Object> runStart = awaitRunStart(rig);
        assertThat(runStart.get("intentRecognized")).isEqualTo(Boolean.TRUE);
    }

    @Test
    void aTurnNobodyRecognisedSaysNo(@TempDir Path cwd) throws Exception {
        // ★ THE OTHER ANSWER ★ no signal at all: the verdict-level answer
        // is NO — and it is a real NO, not an absent field.
        Rig rig = new Rig(cwd);
        awaitTurn(rig, "写一首关于秋天的打油诗");

        Map<String, Object> state = asMap(rig.methods.getState(Map.of()));
        assertThat(state).containsKey("intentRecognized");
        assertThat(state.get("intentRecognized")).isEqualTo(Boolean.FALSE);
    }

    // ------------------------------------------------------------------
    // no verdict is NULL, not FALSE
    // ------------------------------------------------------------------

    @Test
    void aSessionThatHasNotRunYetHasNoVerdictLevelAnswer(@TempDir Path cwd) {
        // ★ THREE STATES ★ null = "the daemon did not say", false = "the
        // daemon said no".  A client that turns an absent bit into a "no"
        // would tell the user "nothing was recognised" about a session that
        // never ran.
        Rig rig = new Rig(cwd);
        Map<String, Object> state = asMap(rig.methods.getState(Map.of()));

        assertThat(state).containsKey("intentRecognized");
        assertThat(state.get("intentRecognized")).isNull();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static void awaitTurn(Rig rig, String prompt) throws Exception {
        @SuppressWarnings("unchecked")
        Map<String, Object> accepted =
                (Map<String, Object>) rig.methods.query(Map.of("prompt", prompt));
        assertThat(accepted).containsEntry("accepted", true);
        awaitRunStart(rig);
    }

    private static Map<String, Object> awaitRunStart(Rig rig) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            for (JsonRpcNotification n : rig.notifications) {
                Object params = n.params();
                if (!(params instanceof Map)) continue;
                Object ev = ((Map<?, ?>) params).get("event");
                if (!(ev instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) ev;
                if ("run_start".equals(m.get("type"))) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> copy = new java.util.LinkedHashMap<>((Map<String, Object>) m);
                    return copy;
                }
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no run_start frame arrived; notifications: "
                + rig.notifications);
    }
}
