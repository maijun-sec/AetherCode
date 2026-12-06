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

package org.aethercode.tools;

import org.aethercode.core.tool.Tool;
import org.aethercode.tools.file.GlobTool;
import org.aethercode.tools.file.GrepTool;
import org.aethercode.tools.history.HistorySearchTool;
import org.aethercode.tools.net.ScholarSearchTool;
import org.aethercode.tools.net.WebFetchTool;
import org.aethercode.tools.net.WebSearchTool;
import org.aethercode.tools.shell.BashTool;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420q — every default a tool ADVERTISES must be the default the code USES.
 *
 * <h2>★ THE DEFECT ★</h2>
 * <p>The bash tool's description said {@code "Default timeout 30s"} while the
 * code used {@code 180_000} — the timeout had been raised in R139 and the
 * sentence the MODEL reads was left behind. The model judges a sandbox
 * boundary from that sentence, so it was judging a boundary that did not
 * exist.
 *
 * <h2>★ WHY EVERY OTHER TOOL IS HERE TOO ★</h2>
 * <p>The other tools were not lying <em>yet</em> — but each of them carried
 * the same number TWICE: once in the description, once in the code. That is
 * the shape that drifted for bash. The fix is one rule for all of them: the
 * number lives in ONE constant and the description is COMPUTED from it.
 *
 * <h2>★ WHY THE EXPECTED VALUES COME FROM SYMBOLS ★</h2>
 * <p>Every assertion below reads the constant by name. A test that spelled
 * {@code 200} itself would be another copy of the truth — and would keep
 * passing after the code changed. The truth is asked of the code, here.
 *
 * <h2>★ THE OTHER HALF LIVES IN A GATE ★</h2>
 * <p>This test answers "does the advertised number equal the real one?". The
 * gate {@code scripts/check-tool-description-truth.py} answers the other
 * half — "is the number a second copy, or is it computed?" — because that
 * one is a property of the SOURCE, not of the runtime.
 */
class ToolDescriptionDefaultsR420qTest {

    @SuppressWarnings("unchecked")
    private static String prop(Tool tool, String name) {
        Map<String, Object> schema = tool.inputSchema();
        Map<String, Object> props = (Map<String, Object>) schema.get("properties");
        Map<String, Object> p = (Map<String, Object>) props.get(name);
        return String.valueOf(p.get("description"));
    }

    @Test
    void theBashToolAdvertisesItsRealTimeout() {
        String schemaDoc = prop(BashTool.build(), "timeout_ms");
        String desc = BashTool.build().description();

        assertThat(schemaDoc)
                .as("★ the schema states the REAL default")
                .contains(String.valueOf(BashTool.DEFAULT_TIMEOUT_MS));
        assertThat(desc)
                .as("★ the sentence the MODEL reads states the REAL default")
                .contains("Default timeout " + (BashTool.DEFAULT_TIMEOUT_MS / 1000) + "s");
        assertThat(desc)
                .as("★ and the stale 30 s default is gone — that was the whole defect")
                .doesNotContain("Default timeout 30s");
    }

    @Test
    void theGlobToolAdvertisesItsRealCap() {
        assertThat(prop(GlobTool.build(), "max_results"))
                .contains(String.valueOf(GlobTool.MAX_RESULTS));
        assertThat(GlobTool.build().description())
                .contains(String.valueOf(GlobTool.MAX_RESULTS));
    }

    @Test
    void theGrepToolAdvertisesItsRealCap() {
        assertThat(prop(GrepTool.build(), "max_results"))
                .contains(String.valueOf(GrepTool.MAX_RESULTS));
        assertThat(GrepTool.build().description())
                .contains(String.valueOf(GrepTool.MAX_RESULTS));
    }

    @Test
    void theWebSearchToolAdvertisesItsRealDefaultAndCap() {
        String doc = prop(WebSearchTool.build(), "num_results");
        assertThat(doc).contains(String.valueOf(WebSearchTool.DEFAULT_NUM_RESULTS));
        assertThat(doc).contains(String.valueOf(WebSearchTool.MAX_NUM_RESULTS));
    }

    @Test
    void theScholarSearchToolAdvertisesItsRealDefaultAndCap() {
        String doc = prop(ScholarSearchTool.build(), "num_results");
        assertThat(doc).contains(String.valueOf(ScholarSearchTool.DEFAULT_NUM_RESULTS));
        assertThat(doc).contains(String.valueOf(ScholarSearchTool.MAX_NUM_RESULTS));
    }

    @Test
    void theWebFetchToolAdvertisesItsRealCapAndTimeout() {
        assertThat(prop(WebFetchTool.build(), "max_chars"))
                .contains(String.valueOf(WebFetchTool.MAX_BODY_CHARS));
        assertThat(prop(WebFetchTool.build(), "timeout_s"))
                .contains(String.valueOf(WebFetchTool.DEFAULT_TIMEOUT_S));
    }

    @Test
    void theHistorySearchToolAdvertisesItsRealDefaults() {
        String maxDoc = prop(HistorySearchTool.build(), "max_results");
        assertThat(maxDoc).contains(String.valueOf(HistorySearchTool.DEFAULT_MAX_RESULTS));
        assertThat(maxDoc).contains(String.valueOf(HistorySearchTool.MAX_RESULTS_CEILING));
        assertThat(prop(HistorySearchTool.build(), "offset"))
                .contains(String.valueOf(HistorySearchTool.DEFAULT_OFFSET));
        assertThat(prop(HistorySearchTool.build(), "context_messages"))
                .contains(String.valueOf(HistorySearchTool.DEFAULT_CONTEXT_MESSAGES));
    }
}
