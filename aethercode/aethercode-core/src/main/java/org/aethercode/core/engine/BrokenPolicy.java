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

import org.aethercode.core.tool.Tool;
import org.slf4j.Logger;

import java.util.Map;

/**
 * R494: A BROKEN PERMISSION POLICY IS NOT AN ALLOW.
 *
 * <p>THE DEFECT this exists for: the judgement used to treat two different
 * things as the same thing --
 *
 * <ul>
 *   <li>the policy took NO POSITION on this call (a legitimate answer); and</li>
 *   <li>the policy THREW (a broken configuration, a policy that raises, a
 *       policy whose dependency is down).</li>
 * </ul>
 *
 * <p>Both fell through to the tool's own {@code checkPermissions}.  Most
 * tools' own check ALLOWS -- the default in {@code Tools} is allow, and only
 * the self-guarding tools refuse -- so a broken permission layer turned into
 * an ALLOW: the tool ran, the policy was broken, and the only trace was a
 * WARN line.
 *
 * <p>THE RULING: a broken policy closes the MUTATING half of the product.
 *
 * <ol>
 *   <li>a call that can have side effects is REFUSED, with a reason the model
 *       can act on and the operator can fix;</li>
 *   <li>a read-only call still falls through to the tool's own check -- that
 *       is a statement about the TOOL, not about the policy, and the product
 *       draws that same line everywhere else ({@code resolveSmart} trusts
 *       {@link Tool#isReadOnly} to auto-allow read-only tools);</li>
 *   <li>the failure is said OUT LOUD, at ERROR, on every execution path.</li>
 * </ol>
 *
 * <p>WHY IT IS ITS OWN CLASS: the reason and the log line are written once
 * here.  Three execution paths report the failure (the executor has two
 * observation paths, the spring-ai adapter a third), and three copies of one
 * sentence is three copies to drift.
 */
public final class BrokenPolicy {

    /**
     * The part of the refusal that says what to DO about it.
     */
    public static final String REMEDY = "fix the permission configuration and retry";

    private BrokenPolicy() {}

    /**
     * True when this call can have side effects -- the half that gets closed.
     *
     * <p>THE LINE IS THE TOOL'S OWN: {@link Tool#isReadOnly} is the tool
     * declaring what it does; the permission layer must not keep a second
     * list of which tools are dangerous.
     */
    public static boolean closes(Tool tool, Map<String, Object> input) {
        return tool != null && !tool.isReadOnly(input);
    }

    /**
     * The one refusal reason.  The model reads it; the operator reads it too.
     */
    public static String message(Tool tool, Throwable cause) {
        String name = tool == null ? "the tool" : tool.name();
        return "The permission policy could not be consulted for '" + name
                + "' (" + detail(cause) + "). The call was refused because it can "
                + "have side effects and the permission layer is broken -- "
                + REMEDY + ".";
    }

    /**
     * The line the log gets.
     */
    public static String reportLine(PermissionGate.Decision decision, String toolName) {
        Throwable cause = decision == null ? null : decision.policyError();
        return "the permission policy failed for '" + toolName + "' ("
                + detail(cause) + "); a call that can have side effects was "
                + "refused -- " + REMEDY;
    }

    /**
     * Say it, loudly, on every path.
     *
     * <p>ERROR, NOT WARN: a broken permission layer that only warns is a
     * broken permission layer nobody sees.
     */
    public static void report(PermissionGate.Decision decision, String toolName, Logger log) {
        if (decision == null || decision.policyError() == null || log == null) {
            return;
        }
        log.error(reportLine(decision, toolName), decision.policyError());
    }

    /** The failure, in one shape -- so the reason and the log line agree. */
    private static String detail(Throwable cause) {
        if (cause == null) {
            return "no detail";
        }
        String message = cause.getMessage();
        return cause.getClass().getSimpleName()
                + (message == null ? "" : ": " + message);
    }
}
