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

/**
 * R429: the Tier-3 paper-compat surface the HTTP+WS transport routes to.
 *
 * <p>&#9670; WHY AN INTERFACE AND NOT THE CLASS &#9670; the paper-compat
 * implementations live in {@code aethercode-orchestration}
 * ({@code AgentArchitectureSelector} / {@code CapabilitySaturationDetector} /
 * {@code RedFlagDetector} / {@code ByzantineDetector} / {@code GlobalPlan} /
 * {@code HierarchicalExecutor}), and orchestration depends on protocol &#8212;
 * so protocol cannot depend on orchestration (that would be a cycle). The
 * HTTP+WS server lives in protocol and routes by hand, so it needs SOMETHING
 * to route the eight {@code paperCompat.*} names to; this eight-method
 * contract is that something, and the daemon installs the
 * orchestration-backed implementation.
 *
 * <p>&#9670; WHY IT EXISTS AT ALL &#9670; the eight names were registered on
 * the STDIO dispatcher only ({@code PaperCompatRpc.register}). The desktop,
 * the TUI and every other HTTP client talk to the HTTP daemon, so all eight
 * answered {@code -32601 method not found} &#8212; a capability that existed
 * in the product and could not be reached by the app the user actually runs.
 * This is the R720 {@code memory/*} gap and the R367
 * {@code permission/*}/{@code grants/*} gap, one surface over.
 *
 * <p>&#9670; THE NAMES LIVE IN ONE PLACE &#9670; this contract carries the
 * eight HANDLERS, not the eight wire names. The wire names are declared once,
 * in {@code PaperCompatRpc} (the stdio registration) and in the HTTP
 * dispatch switch (the HTTP route) &#8212; and
 * {@code scripts/check-transport-parity.py} is what keeps those two copies
 * from drifting, which is the whole point of the gate.
 */
public interface PaperCompatPort {

    /** {@code paperCompat.architecture.recommend} */
    Object architectureRecommend(Object params);

    /** {@code paperCompat.saturation.assess} */
    Object saturationAssess(Object params);

    /** {@code paperCompat.redflag.inspect} */
    Object redflagInspect(Object params);

    /** {@code paperCompat.byzantine.observe} */
    Object byzantineObserve(Object params);

    /** {@code paperCompat.byzantine.flagged} */
    Object byzantineFlagged(Object params);

    /** {@code paperCompat.byzantine.reset} */
    Object byzantineReset(Object params);

    /** {@code paperCompat.voting.firstToAheadByK} */
    Object votingFirstToAheadByK(Object params);

    /** {@code paperCompat.plan.executeSequence} */
    Object planExecuteSequence(Object params);
}
