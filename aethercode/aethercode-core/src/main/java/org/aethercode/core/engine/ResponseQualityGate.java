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

/**
 * R419n (B7): the RED-FLAG GATE — the hook MAKER asks for
 * (arXiv:2511.09030).
 *
 * <p>MAKER's finding: when a response is pathologically long or
 * malformed, <b>throw it away and resample</b> rather than repairing
 * the parser — a malformed response is evidence that the reasoning
 * behind it is wrong too.
 *
 * <p>AetherCode already HAD a detector
 * ({@code org.aethercode.orchestration.verifier.RedFlagDetector}),
 * but it was a <b>passive inspection tool</b>: the model could call
 * it, nothing consulted it. So the mechanism the paper describes
 * did not exist in the engine.
 *
 * <p>Why an interface here and not the detector itself: the
 * detector lives in {@code aethercode-orchestration}, which sits
 * ABOVE {@code aethercode-core} in the dependency graph — the
 * engine cannot name it. The interface is the seam; the
 * orchestration module supplies the implementation
 * ({@code RedFlagResponseQualityGate}).
 *
 * <p>The gate is consulted ONCE per model turn, on the assembled
 * response text. A rejected response is <b>not</b> committed to the
 * transcript, its tool calls are <b>not</b> executed, and the model
 * is asked again (bounded — see
 * {@link QueryEngine#setMaxResamples(int)}).
 *
 * @see QueryEngine#setResponseQualityGate(ResponseQualityGate)
 */
public interface ResponseQualityGate {

    /**
     * Inspect one model response.
     *
     * @param responseText the assistant's assembled text for this
     *   turn (may be empty when the turn produced only tool calls)
     * @return {@code null} when the response is acceptable; otherwise
     *   a short reason why it must be discarded
     */
    String rejectReason(String responseText);

    /** convenience: does this response have to be thrown away? */
    default boolean shouldDiscard(String responseText) {
        return rejectReason(responseText) != null;
    }
}
