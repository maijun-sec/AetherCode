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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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

import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420b: THE CAPABILITY LEVEL HAS TO REACH THE WIRE.
 *
 * <p>★ WHY THE WIRE MATTERS ★ R419z put the names of the counters the
 * suite could not measure on the wire. But a counter is an
 * <b>instrument</b>; the reader of a scorecard asks what the run never
 * <b>tried</b>. If the capability level stays inside the daemon, the
 * client sees "three counters are missing" and has to guess what that
 * means about the run — and the guess it will make is "the suite
 * covered delegation and found it unremarkable".
 *
 * <p>★ WHAT IS PINNED ★ the report map carries the coverage map, the
 * names of the uncovered capabilities, and a sentence that says what
 * "not covered" means.
 */
class AetherCodeMethodsEvalCapabilityR420bTest {

    private static final class IdleClient implements ChatClient {
        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            return Stream.of(new StreamEvent.RunStart("run-1", "minimax"));
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static AetherCodeMethods methods(Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        engine.setChatClient(new IdleClient());
        return new AetherCodeMethods(engine, n -> { });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    @Test
    @SuppressWarnings("unchecked")
    void theReportCarriesTheCapabilityCoverage(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);
        m.recordEvalResult(new EvalResult("A1.demo", 0, "ok", List.of(),
                0.10, 10, 20, 100, null, Map.of(
                        "capabilities_not_applicable",
                        List.of("plan_decomposition", "agent_delegation")),
                1.0, true));

        Map<String, Object> resp = asMap(m.evalLastReport(Map.of()));
        Map<String, Object> report = (Map<String, Object>) resp.get("report");

        assertThat(report)
                .as("★ A FIELD THAT IS COMPUTED BUT NOT PUT IS A FIELD NOBODY CAN "
                        + "SEE ★ — the report has to carry the capability level or the "
                        + "client is back to guessing what the run never tried")
                .containsKeys("capabilityCoverage", "notApplicableCapabilities",
                        "notApplicableCapabilityReason");

        assertThat((java.util.Collection<String>) report.get("notApplicableCapabilities"))
                .as("the names of the capabilities the suite never covered")
                .containsExactlyInAnyOrder("plan_decomposition", "agent_delegation");

        assertThat((Map<String, Boolean>) report.get("capabilityCoverage"))
                .as("the covered ones are in the map too — 'what did this run cover' "
                        + "is the question a reader starts from")
                .containsEntry("agent_delegation", false)
                .containsEntry("plan_decomposition", false);

        assertThat((String) report.get("notApplicableCapabilityReason"))
                .as("and a sentence that says what 'not covered' means")
                .contains("not covered");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSuiteThatCoveredEverythingSaysSo(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);
        m.recordEvalResult(new EvalResult("A1.demo", 0, "ok", List.of(),
                0.10, 10, 20, 100, null, Map.of(
                        "capabilities_not_applicable", List.of()),
                1.0, true));

        Map<String, Object> resp = asMap(m.evalLastReport(Map.of()));
        Map<String, Object> report = (Map<String, Object>) resp.get("report");

        assertThat((java.util.Collection<String>) report.get("notApplicableCapabilities")).isEmpty();
        assertThat((Map<String, Boolean>) report.get("capabilityCoverage"))
                .as("★ THE COVERAGE MAP MUST STILL LIST EVERY CAPABILITY ★ an empty "
                        + "map would say 'nothing to say' instead of 'everything was "
                        + "covered'")
                .containsEntry("agent_delegation", true)
                .containsEntry("plan_decomposition", true);
        assertThat((String) report.get("notApplicableCapabilityReason"))
                .contains("every capability");
    }
}
