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

package org.aethercode.permission.prompt;

import org.aethercode.permission.grants.GrantDecision;
import org.aethercode.permission.grants.GrantScope;

import java.util.ArrayList;
import java.util.List;

/**
 * R493: the ANSWERS a plan review offers.
 *
 * <p>★ WHY A SEPARATE MATRIX ★ the consent matrix
 * ({@link ConsentOptionMatrix}) answers "may this tool call happen",
 * and its ten answers are about a tool rule: allow it once, allow it for
 * the session, allow it for the project, allow it for me -- and the
 * same four ways to deny. A plan review asks a different question:
 * "is this the plan you want?" The interesting answer there is the
 * VERDICT on one plan, plus the one scope that makes sense for a plan
 * (this session: a plan belongs to the work of one session).
 *
 * <p>★ WHY THE SAME RECORD ★ the wire shape is the one
 * {@link ConsentOption} already has -- index, kind, label, hotkey,
 * scope, decision -- so both renderers draw a plan review with the
 * buttons they already have, and the daemon can answer it with the
 * machinery it already has.
 *
 * <p>★ WHAT THE "SESSION" ANSWER DOES ★ the daemon installs a session
 * rule for the plan tool when the user picks it, and the rule
 * short-circuits every later call of that tool -- so "approve plans
 * for the rest of this session" really does stop the reviews.
 *
 * <p>★ WHY THERE IS NO "REJECT FOR THE SESSION" ★ rejecting a plan
 * means the plan is not stored, and the todo list is how the model
 * tracks its own work: a standing rejection would freeze the list for
 * the rest of the session, which is not what "stop asking me about
 * plans" means. The permission mode is the switch that stops the
 * reviews without rejecting anything.
 */
public final class PlanOptionMatrix {

    private PlanOptionMatrix() {}

    /**
     * The three answers a plan review offers.
     *
     * <p>Index 1 approves this plan, index 2 approves this plan and
     * stops the reviews for the session, index 3 rejects it.
     */
    public static List<ConsentOption> build() {
        List<ConsentOption> out = new ArrayList<>(3);

        // 1: this plan only. An ONCE answer remembers nothing, so no
        // rule is installed and the next DIFFERENT plan is reviewed
        // again.
        out.add(new ConsentOption(
                1, OptionKind.ONCE,
                "Approve this plan",
                "a",
                GrantScope.SESSION,
                GrantDecision.ALLOW,
                null));

        // 2: this plan and every later one in this session. A STANDARD
        // answer carries its scope, so the daemon installs the rule
        // and the reviews stop.
        out.add(new ConsentOption(
                2, OptionKind.STANDARD,
                "Approve plans for the rest of this session",
                "A",
                GrantScope.SESSION,
                GrantDecision.ALLOW,
                null));

        // 3: reject. The model is told what to do next (ask the user
        // how to change the plan, then write a new one).
        out.add(new ConsentOption(
                3, OptionKind.ONCE,
                "Reject this plan",
                "d",
                GrantScope.SESSION,
                GrantDecision.DENY,
                null));

        return out;
    }
}
