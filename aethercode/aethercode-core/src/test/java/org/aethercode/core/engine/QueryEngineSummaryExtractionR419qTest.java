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

import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419q (B6): the summary text has to come out of the spliced list
 * for BOTH shapes of summary message.
 *
 * <p>★ THE DEFECT ★ the extraction looked for
 * {@code metadata["summary"] == true}. Only the ORPHAN compactor
 * ({@code CompactGate}) sets that flag; the production one
 * ({@code StructuredCompactor8}) sets
 * {@code kind = "structured-summary-8"} instead. ⇒ in production the
 * extraction returned the EMPTY STRING ⇒ the snapshot's
 * {@code summary} field was empty ⇒ the desktop's "View original"
 * comparison had nothing to compare against, and the fidelity probe
 * would have measured against an empty summary (every score 0, for a
 * reason that has nothing to do with the summary's quality).
 *
 * <p>★ AND WHY THE PREFIX IS STRIPPED ONLY FOR THE FLAG SHAPE ★ the
 * production summary is a multi-section document whose first blank
 * line is a SECTION BREAK — stripping "everything before the first
 * blank line" there would keep exactly one section.
 */
class QueryEngineSummaryExtractionR419qTest {

    @Test
    void theProductionShapeYieldsTheWholeSummary() {
        Message summaryMsg = new Message(
                "s1", Role.ASSISTANT,
                List.of(new ContentBlock.TextBlock(
                        "## Goal\ndo the thing\n\n## Progress\nhalfway")),
                null, Map.of("kind", "structured-summary-8"));

        String s = QueryEngine.extractSummaryFromSpliced(List.of(summaryMsg));

        assertTrue(s.contains("## Goal"), "the summary must be found, got: " + s);
        assertTrue(s.contains("## Progress"),
                "★ the WHOLE summary, not just the first section — got: " + s);
    }

    @Test
    void theFlagShapeStripsTheBanner() {
        Message summaryMsg = new Message(
                "s1", Role.USER,
                List.of(new ContentBlock.TextBlock(
                        "[Conversation compacted — earlier turns replaced by the summary below]"
                        + "\n\nthe real summary")),
                null, Map.of("summary", true));

        assertEquals("the real summary",
                QueryEngine.extractSummaryFromSpliced(List.of(summaryMsg)));
    }

    @Test
    void aMessageThatIsNotASummaryYieldsNothing() {
        Message plain = Message.userText("just a user turn");
        assertEquals("", QueryEngine.extractSummaryFromSpliced(List.of(plain)));
        assertEquals("", QueryEngine.extractSummaryFromSpliced(List.of()));
    }
}
