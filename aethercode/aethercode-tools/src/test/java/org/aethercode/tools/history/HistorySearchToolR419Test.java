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

package org.aethercode.tools.history;

import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.transcript.Transcript;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — "forget freely, grep later": the agent must be able to
 * SEARCH ITS OWN HISTORY, including the messages a compaction
 * dropped from the context window.
 *
 * <p>The transcript is append-only, so the history survives the
 * compaction that removed it from the model's context. Before this
 * tool there was no read side at all — the agent had two states,
 * "in the window" (expensive) or "gone" (must be re-derived by
 * redoing the work).
 */
class HistorySearchToolR419Test {

    private static Path writeTranscript(Path dir, String sessionId) throws Exception {
        Path file = dir.resolve(sessionId + ".jsonl");
        Transcript t = new Transcript(file);
        t.append(Message.userText("please rename the module to billing"));
        t.append(Message.assistantToolUse(List.of(new ContentBlock.ToolUseBlock(
                "call-1", "file_write", Map.of("file_path", "src/Billing.java")))));
        t.append(Message.toolResult("call-1", "wrote src/Billing.java", false));
        t.append(Message.assistantText("done — the module is now Billing.java"));
        return file;
    }

    @Test
    void findsAMessageInTheTranscript(@TempDir Path dir) throws Exception {
        Path file = writeTranscript(dir, "s1");
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        ctx.setExtra(org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY, file);

        Tool.ToolResult r = HistorySearchTool.call(
                Map.of("pattern", "billing"), ctx);

        assertThat(r.isError()).isFalse();
        String out = String.valueOf(r.output());
        assertThat(out).contains("match");
        assertThat(out).contains("Billing.java");
    }

    @Test
    void countOnlyReturnsTheCountWithoutTheContent(@TempDir Path dir) throws Exception {
        Path file = writeTranscript(dir, "s1");
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        ctx.setExtra(org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY, file);

        Tool.ToolResult r = HistorySearchTool.call(
                Map.of("pattern", "billing", "count_only", true), ctx);

        String out = String.valueOf(r.output());
        assertThat(out).contains("matches:");
        assertThat(out)
                .as("count_only must NOT return the matching content")
                .doesNotContain("Billing.java");
    }

    @Test
    void reportsTheToolThatProducedAMatch(@TempDir Path dir) throws Exception {
        // the per-match provenance: which turn, and which tool call.
        Path file = writeTranscript(dir, "s1");
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        ctx.setExtra(org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY, file);

        Tool.ToolResult r = HistorySearchTool.call(
                Map.of("pattern", "file_write"), ctx);

        String out = String.valueOf(r.output());
        assertThat(out).contains("file_write");
    }

    @Test
    void anUnwiredTranscriptSaysSoInsteadOfGuessing(@TempDir Path dir) {
        // no transcript published in the extras — the tool must NOT
        // guess a path. It says the history is unavailable.
        Tool.CallContext ctx = Tool.CallContext.of("s1");

        Tool.ToolResult r = HistorySearchTool.call(Map.of("pattern", "x"), ctx);

        assertThat(r.isError()).isTrue();
        assertThat(String.valueOf(r.output())).contains("no session transcript");
    }

    @Test
    void anInvalidPatternIsRejectedNotThrown(@TempDir Path dir) throws Exception {
        Path file = writeTranscript(dir, "s1");
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        ctx.setExtra(org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY, file);

        Tool.ToolResult r = HistorySearchTool.call(Map.of("pattern", "([unclosed"), ctx);

        assertThat(r.isError()).isTrue();
        assertThat(String.valueOf(r.output())).contains("invalid pattern");
    }

    @Test
    void theToolIsReadOnly() {
        // a false isReadOnly would make the permission model ask the
        // user for a pure read.
        assertThat(HistorySearchTool.build().isReadOnly(Map.of("pattern", "x"))).isTrue();
    }
}
