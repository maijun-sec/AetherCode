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

package org.aethercode.tools.shell;

import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420q — the bash tool's DESCRIPTION stated a default timeout that was not
 * the real default.
 *
 * <h2>★ THE DEFECT THIS PINS ★</h2>
 * <p>The timeout was raised from 30 s to 180 s in R139 (a fresh
 * {@code mvn test} needs 1-2 minutes just for the dependency download). The
 * schema said {@code 180 000}, the code used {@code 180 000} — and the one
 * sentence the MODEL reads still said {@code "Default timeout 30s"}.
 *
 * <p>★ That matters more than it looks: the model's judgement about a
 * sandbox boundary ("will this build finish in time?") rests on the
 * description. A description that describes an earlier version of the tool
 * is a description of a tool that does not exist.
 *
 * <h2>★ WHY THE FIX IS A CONSTANT, NOT A CORRECTED NUMBER ★</h2>
 * <p>Correcting the number would leave FOUR copies of it (schema, tool
 * description, error text, call site), and the next bump would miss one
 * again — the copy that drifts is the one nobody reads twice, and the one
 * nobody reads twice is the one the model reads. So the descriptions are
 * now COMPUTED from {@link BashTool#DEFAULT_TIMEOUT_MS}: there is no literal
 * left in them to fall behind.
 *
 * <h2>★ WHY THIS ALSO FIXES A PIN THAT WAS PINNING A COPY ★</h2>
 * <p>{@code BashToolR139DefaultTimeoutTest} asserted that the SOURCE
 * contains the literal {@code "180 000 (3 min)"}. That literal is exactly
 * what this round removed, so the pin was pinning a copy of the truth
 * rather than the truth — and it could not have caught the defect it was
 * near. It now measures the RUNTIME description.
 */
class BashToolDescriptionR420qTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> prop(Tool tool, String name) {
        Map<String, Object> schema = tool.inputSchema();
        Map<String, Object> props = (Map<String, Object>) schema.get("properties");
        return (Map<String, Object>) props.get(name);
    }

    @Test
    void theDefaultTimeoutIsOneConstant() {
        assertThat(BashTool.DEFAULT_TIMEOUT_MS)
                .as("★ the default timeout is pinned so a silent change is visible")
                .isEqualTo(180_000);
    }

    @Test
    void theDescriptionTheModelReadsStatesTheRealDefault() {
        String desc = BashTool.build().description();

        assertThat(desc)
                .as("★ the MODEL reads this sentence — it must state the real default")
                .contains("Default timeout " + (BashTool.DEFAULT_TIMEOUT_MS / 1000) + "s");
        assertThat(desc)
                .as("★ the stale 30 s default is gone (that was the whole defect)")
                .doesNotContain("Default timeout 30s");
    }

    @Test
    void theSchemaStatesTheSameNumber() {
        String schemaDesc = String.valueOf(prop(BashTool.build(), "timeout_ms").get("description"));

        assertThat(schemaDesc)
                .as("★ the schema and the description must not disagree")
                .contains(String.valueOf(BashTool.DEFAULT_TIMEOUT_MS));
        assertThat(schemaDesc)
                .contains("(" + (BashTool.DEFAULT_TIMEOUT_MS / 60_000) + " min)");
    }

    @Test
    void theErrorTextStatesTheSameNumber() {
        // the "command is required" error tells the model what the
        // parameters are — it is a THIRD place the number used to live.
        // The null context is safe: the parameter check comes before
        // the context is ever read.
        Tool.ToolResult r = BashTool.build().call(Map.of(), null).join();

        assertThat(r.isError()).isTrue();
        assertThat(String.valueOf(r.output()))
                .as("★ the parameter list repeats the default — it must be the same number")
                .contains("default " + BashTool.DEFAULT_TIMEOUT_MS);
    }
}
