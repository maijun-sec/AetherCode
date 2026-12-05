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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419q (B6): the daemon-side switch for the automatic compaction
 * fidelity probe.
 *
 * <p>★ WHAT IS PINNED ★ the AUTOMATIC measurement is opt-in. It
 * spends one model call per compaction, so a daemon started without
 * {@code AETHERCODE_COMPACT_FIDELITY_PROBE} must behave exactly as
 * before. The ON-DEMAND path ({@code compact/probe}) is always
 * available — the ability to ask the question must never be behind a
 * flag, only the automatic spending of model calls is.
 */
class DaemonRunnerFidelityProbeR419qTest {

    @Test
    void theAutomaticProbeIsOptIn() {
        assertTrue(!DaemonRunner.fidelityProbeEnabled(null),
                "no env var must mean no automatic probe");
        assertTrue(!DaemonRunner.fidelityProbeEnabled(""),
                "an empty env var must mean no automatic probe");
        assertTrue(!DaemonRunner.fidelityProbeEnabled("0"),
                "0 must mean no automatic probe");
        assertTrue(!DaemonRunner.fidelityProbeEnabled("off"),
                "an unrecognised value must mean no automatic probe");
        assertTrue(DaemonRunner.fidelityProbeEnabled("1"));
        assertTrue(DaemonRunner.fidelityProbeEnabled("true"));
        assertTrue(DaemonRunner.fidelityProbeEnabled("YES"));
        assertTrue(DaemonRunner.fidelityProbeEnabled(" true "));
    }
}
