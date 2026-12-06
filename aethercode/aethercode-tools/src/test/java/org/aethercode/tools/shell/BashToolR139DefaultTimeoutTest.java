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

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BashTool default timeout bumped from 30s to
 * 180s (3 minutes) so a fresh `mvn -q -B test` doesn't
 * always trip the timeout loop.
 */
class BashToolR139DefaultTimeoutTest {

    @Test
    void defaultTimeoutIs180Seconds() throws Exception {
        // The default lives in ONE constant now (R420q). Verify by
        // reading the source for the constant, then verify the
        // RUNTIME description.
        String src = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(
                        "src/main/java/org/aethercode/tools/shell/BashTool.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        // R139 marker.
        assertEquals(true, src.contains("DEFAULT_TIMEOUT_MS = 180_000"),
                "R139: BashTool's default timeout should be 180_000 in one constant; not found in source");
        // The old default should be gone.
        assertEquals(false, src.contains(": 30_000") && !src.contains("30_000ms"),
                "R139: 30_000 default should be replaced by 180_000");
        // ★ R420q: THIS USED TO PIN A SOURCE LITERAL ★ it asserted that
        // the source contains the text "180 000 (3 min)". That literal
        // was a COPY of the truth, and the copy is what drifted: the
        // schema said 180 000 while the sentence the MODEL reads said
        // 30 s. A pin on the copy cannot catch the copy drifting, so
        // the intent is now measured where the model reads it — the
        // built tool's schema.
        //
        // ★ AND IT USED TO PIN A SPELLING ★ the literal was "180 000"
        // (a thousands separator); the computed value renders as
        // "180000". The MEANING is what matters here, so the assertion
        // asks for the number and the minutes — not for one spelling of
        // the number.
        @SuppressWarnings("unchecked")
        java.util.Map<String, java.util.Map<String, Object>> props =
                (java.util.Map<String, java.util.Map<String, Object>>)
                        ((java.util.Map<String, Object>) BashTool.build().inputSchema())
                                .get("properties");
        String timeoutDoc = String.valueOf(props.get("timeout_ms").get("description"));
        assertEquals(true,
                timeoutDoc.contains(String.valueOf(BashTool.DEFAULT_TIMEOUT_MS))
                        && timeoutDoc.contains("(" + (BashTool.DEFAULT_TIMEOUT_MS / 60_000) + " min)"),
                "R139: the schema doc should say the default and its length in minutes; it says: " + timeoutDoc);
    }
}
