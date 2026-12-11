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

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;

import java.util.Map;

/**
 * ★ R489: THE ONE PLACE THAT DECIDES ★
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the permission judgement used to be written
 * out more than once: the engine's streaming executor had one copy per
 * observation path (the queue-based one and the sink-based one), and the
 * spring-ai tool adapter had a third.  Three copies of one judgement is
 * three answers to "may this tool call proceed?" -- and when one of them is
 * edited, the others do not change and **nothing goes red**: the two
 * execution paths simply judge differently.
 *
 * <p>★ THE SHAPE ★ the judgement is a pure function of
 * (policy, tool, input, context) -&gt; a {@link Decision}:
 *
 * <ol>
 *   <li>the policy is asked first; a policy that took no position falls
 *       through to the tool's own {@code checkPermissions}, while a policy
 *       that <em>threw</em> closes the mutating half (see
 *       {@link BrokenPolicy});</li>
 *   <li>a {@code Deny} stops the call and says why;</li>
 *   <li>an {@code Ask} stops the call too -- whether that is "ask the user"
 *       or "fail closed" is the CALLER's business, because only the caller
 *       knows whether it can put a question in front of the user;</li>
 *   <li>an {@code Allow} may rewrite the input, and the rewritten input is
 *       what the tool receives.</li>
 * </ol>
 *
 * <p>★ WHY THE SIDE EFFECTS ARE NOT HERE ★ counting a denial, recording an
 * audit entry and logging are the CALLER's business: the engine's executor
 * counts them, the adapter does not, and a shared judgement must not force
 * one path's counters onto another.  So this class counts nothing, audits
 * nothing and logs nothing -- it answers, and the caller acts.
 *
 * <p>★ WHY IT LIVES NEXT TO THE POLICY ★ {@link PermissionPolicy} is the
 * thing this class asks, and the policy interface belongs to the engine's
 * execution layer; keeping the two together keeps the dependency one-way
 * (this package already depends on
 * {@link org.aethercode.core.permission.PermissionResult}, never the other
 * way round).
 */
public final class PermissionGate {

    /** What the gate decided. */
    public enum Kind {
        /** The call may proceed; {@code updatedInput} is what the tool receives. */
        ALLOW,
        /** The call is refused; {@code message} says why (the model reads it). */
        DENY,
        /** The call needs a human; {@code message} is the question. */
        ASK,
        /** The check itself failed; {@code toolCheckError} says how. */
        ERROR
    }

    /**
     * The decision, and everything a caller needs in order to act on it.
     *
     * <p>★ IT IS DATA, NOT BEHAVIOUR ★ a decision has no side effects: it
     * does not count, does not audit and does not log.  That is what lets
     * two execution paths share one judgement without one path's counters
     * leaking into the other's.
     *
     * @param kind what was decided
     * @param message the reason (DENY), the question (ASK), or null
     * @param updatedInput the input the tool receives (ALLOW)
     * @param note the user's own comment on the approval (ALLOW)
     * @param options the options the question offers (ASK)
     * @param policyError the policy's failure, when it threw (a mutating call
     *                    was then refused; a read-only one fell through to
     *                    the tool's own check)
     * @param toolCheckError the tool's own check failure (ERROR)
     */
    public record Decision(Kind kind,
                           String message,
                           Map<String, Object> updatedInput,
                           String note,
                           Map<String, Object> options,
                           Throwable policyError,
                           Throwable toolCheckError) {

        /** The call may proceed with {@code updatedInput}. */
        public static Decision allow(Map<String, Object> updatedInput, String note) {
            return allow(updatedInput, note, null);
        }

        /**
         * The call may proceed, and the policy's failure (if it had one) is
         * carried along.
         *
         * <p>★ WHY EVERY BRANCH CARRIES IT ★ a policy that threw took no
         * position, and the call then went on under the tool's own check.  The
         * caller still has to be able to SAY that -- and a decision that
         * swallowed the failure would make the fallback invisible: the tool
         * ran, the policy was broken, and nothing was logged.  So the error
         * rides on the decision, whatever the verdict is.
         */
        public static Decision allow(Map<String, Object> updatedInput,
                                     String note,
                                     Throwable policyError) {
            return new Decision(Kind.ALLOW, null,
                    updatedInput == null ? Map.of() : updatedInput,
                    note, Map.of(), policyError, null);
        }

        /** The call is refused; {@code message} goes to the model. */
        public static Decision deny(String message) {
            return deny(message, null);
        }

        /** The call is refused, and the policy's failure (if it had one) rides along. */
        public static Decision deny(String message, Throwable policyError) {
            return new Decision(Kind.DENY, message, Map.of(), null, Map.of(),
                    policyError, null);
        }

        /** The call needs a human. */
        public static Decision ask(String question, Map<String, Object> options) {
            return ask(question, options, null);
        }

        /** The call needs a human, and the policy's failure (if it had one) rides along. */
        public static Decision ask(String question,
                                   Map<String, Object> options,
                                   Throwable policyError) {
            return new Decision(Kind.ASK, question, Map.of(), null,
                    options == null ? Map.of() : options, policyError, null);
        }

        /** The check itself failed. */
        public static Decision error(Throwable toolCheckError, Throwable policyError) {
            return new Decision(Kind.ERROR, null, Map.of(), null, Map.of(),
                    policyError, toolCheckError);
        }

        /** True when the call may proceed. */
        public boolean allowed() {
            return kind == Kind.ALLOW;
        }
    }

    private PermissionGate() {}

    /**
     * The one judgement.  Every tool-execution path calls this; none of them
     * asks the policy or the tool on its own.
     *
     * @param policy the live policy, or null when there is none
     * @param tool the tool about to run
     * @param input the input the model asked for
     * @param ctx the call context
     * @return the decision -- never null
     */
    public static Decision evaluate(PermissionPolicy policy,
                                    Tool tool,
                                    Map<String, Object> input,
                                    Tool.CallContext ctx) {
        PermissionResult pr = null;
        Throwable policyError = null;
        if (policy != null) {
            try {
                pr = policy.check(tool, input, ctx).get();
            } catch (Exception e) {
                // ★ R494: A BROKEN POLICY IS NOT "NO POSITION" ★ it used to
                //   fall through to the tool's own check, exactly like a
                //   policy that answered "I don't know" -- and most tools'
                //   own check ALLOWS, so a broken permission layer turned
                //   into an ALLOW.  ⇒ ⇒ ⇒ A policy that THREW closes the
                //   mutating half: the call is refused, with a reason the
                //   model can act on and the operator can fix.  A read-only
                //   call still falls through -- the tool's own check is a
                //   statement about the TOOL, not about the policy.
                //   The error is carried, not swallowed: the CALLER logs it.
                policyError = e;
                pr = null;
                if (BrokenPolicy.closes(tool, input)) {
                    return Decision.deny(BrokenPolicy.message(tool, e), e);
                }
            }
        }
        if (pr == null) {
            try {
                pr = tool.checkPermissions(input, ctx).get();
            } catch (Exception e) {
                return Decision.error(e, policyError);
            }
        }
        if (pr == null) {
            // ★ A CHECK THAT ANSWERED NOTHING ★ the tool's own check returned
            //   a null verdict.  Before this class existed that was a
            //   NullPointerException deep inside the executor; it is now a
            //   decision the caller can report.
            return Decision.error(
                    new IllegalStateException("the permission check returned no result"),
                    policyError);
        }
        if (pr instanceof PermissionResult.Deny d) {
            return Decision.deny(d.message(), policyError);
        }
        if (pr instanceof PermissionResult.Ask a) {
            return Decision.ask(a.question(), a.options(), policyError);
        }
        PermissionResult.Allow allow = (PermissionResult.Allow) pr;
        return Decision.allow(allow.updatedInput(), allow.note(), policyError);
    }
}
