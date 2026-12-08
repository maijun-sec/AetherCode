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

package org.aethercode.permission;

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Hook the TUI / CLI implements to surface a permission ask to the user. The prompter
 * resolves with either an {@link PermissionResult.Allow} (possibly with rewritten input)
 * or a {@link PermissionResult.Deny}.
 *
 * <p>★ IF THE PROMPTER IS NULL, EVERY CALL IS ALLOWED ★ the policy's ask path has
 * nobody to ask, so it returns {@code Allow} -- read-only tools and mutating tools
 * alike. (This used to be described the other way round: that a missing prompter
 * denies the mutating calls. The code is what it is, and a reader told otherwise
 * makes a safety decision on a false premise.)
 */
@FunctionalInterface
public interface ToolPermissionPrompter {
    CompletableFuture<PermissionResult> ask(Tool tool, Map<String, Object> input, String question);

    /**
     * ★ R477: the same ask, with the call's CATEGORISATION already
     * computed.
     *
     * <p>The categorisation comes from the rule table
     * ({@link org.aethercode.permission.CategoryMatcher}) and the
     * consent matrix publishes it as the "why am I being asked"
     * explanation plus the wildcard pair's subject.  The policy
     * computes it when a rule needs it (a category rule) and hands
     * it down, so the common case -- no category rule -- costs
     * nothing and the ask path categorises exactly once.
     *
     * <p>★ {@code null} MEANS "NOT COMPUTED" ★ the policy passes
     * {@code null} when no rule needs the categories, so the
     * prompter knows it has to categorise the call itself.  An
     * EMPTY categorisation is a different thing: it is the honest
     * answer "no rule fired".
     *
     * <p>★ WHY A DEFAULT METHOD ★ every existing prompter (the JLine
     * one, the test stubs) implements the three-argument form.  A
     * new abstract method would break every one of them, and a
     * broken stub is the silent-death shape R735 chased.  The
     * default delegates, so an old prompter keeps working -- it just
     * does not get the categorisation.
     */
    default CompletableFuture<PermissionResult> ask(
            Tool tool, Map<String, Object> input, String question,
            org.aethercode.permission.categorize.CategoryResult categorization) {
        return ask(tool, input, question);
    }
}
