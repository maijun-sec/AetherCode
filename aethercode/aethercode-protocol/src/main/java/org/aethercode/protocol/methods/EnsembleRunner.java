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
 * R419s (B9): the ensemble entry point the daemon routes to.
 *
 * <p>★ WHY AN INTERFACE AND NOT THE CLASS ★ the multi-agent strategies
 * live in {@code aethercode-orchestration}, and orchestration depends on
 * protocol — so protocol cannot depend on orchestration (that would be a
 * cycle). The HTTP+WS server lives in protocol and has a hand-rolled
 * dispatch switch, so it needs SOMETHING to route {@code ensemble/run}
 * to; this one-method contract is that something, and the daemon
 * installs the orchestration-backed implementation.
 *
 * <p>★ THE STDIO PATH DOES NOT USE IT ★ there the orchestration class
 * registers itself on the dispatcher. Both paths end at the same
 * implementation — the daemon installs ONE instance — because a method
 * that means two different things on two transports is the R720
 * memory/* shape again.
 */
@FunctionalInterface
public interface EnsembleRunner {

    /**
     * Run one ensemble.
     *
     * @param params {@code {prompt, agents, strategy?, voteMode?, rounds?, sessionId?}}
     * @return the result map ({@code ok:true} + the winner, or
     *         {@code ok:false} + a reason)
     */
    Object run(Object params);
}
