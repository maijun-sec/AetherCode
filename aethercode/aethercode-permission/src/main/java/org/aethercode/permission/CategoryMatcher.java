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

import org.aethercode.core.tool.Tool;
import org.aethercode.permission.categorize.CategoryResult;
import org.aethercode.permission.categorize.RiskCategorizer;
import org.aethercode.permission.categorize.ToolCall;

import java.util.List;
import java.util.Map;

/**
 * R477: the rule table, and the CATEGORY dimension it gives the
 * permission rules.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ R477 gave {@link Rule} a third
 * dimension -- the category ("allow all {@code shell.package_install}
 * in this project").  A rule that names a category can only be
 * matched by a caller that knows the call's categories, and the
 * categories come from the rule table
 * ({@link RiskCategorizer} + {@code DefaultRules}).
 *
 * <p>★ ONE TABLE, ONE OWNER ★ the rule table used to be built in
 * two places -- the JSON-RPC prompter had its own static instance,
 * and the policy had none at all.  Two instances of the same class
 * are not two truths (the table is the same code), but two
 * <em>tables</em> would be: the moment one of them grew a rule the
 * other would answer a different question.  So the table lives here
 * and everybody asks the same one.
 *
 * <p>★ THE LAZY PART ★ categorising a call is not free, and
 * {@code ProjectPermissionPolicy.check} runs on EVERY tool call.
 * So the categories are computed only when some rule actually needs
 * them -- i.e. when a bucket holds a category rule
 * ({@link #needsCategories}).  In the common case (no category
 * rule) the policy pays nothing.
 */
public final class CategoryMatcher {

    /** ★ THE ONE RULE TABLE ★ */
    private static final RiskCategorizer CATEGORIZER = new RiskCategorizer();

    private CategoryMatcher() {}

    /**
     * The categories the rule table emits for this call.
     *
     * @param toolName the tool's name (the categoriser keys on it)
     * @param input    the tool's input (the categoriser keys on the
     *                 arguments -- the command, the path, ...)
     */
    public static CategoryResult categorize(String toolName, Map<String, Object> input) {
        if (toolName == null) return CategoryResult.empty();
        return CATEGORIZER.categorize(new ToolCall(toolName, input == null ? Map.of() : input));
    }

    /** The same, from a {@link Tool}. */
    public static CategoryResult categorize(Tool tool, Map<String, Object> input) {
        return tool == null ? CategoryResult.empty() : categorize(tool.name(), input);
    }

    /** The categories only (the explanation carries the rule ids
     *  separately -- see {@link org.aethercode.permission.categorize.RiskExplanation}). */
    public static List<String> categoriesOf(Tool tool, Map<String, Object> input) {
        return categorize(tool, input).categories();
    }

    /**
     * Does any of the given buckets hold a CATEGORY rule?
     *
     * <p>The answer decides whether the caller has to categorise the
     * call at all.  A bucket with only tool + prompt rules can be
     * matched without the categories, so the caller skips the
     * categorisation entirely.
     */
    @SafeVarargs
    public static boolean needsCategories(List<Rule>... buckets) {
        for (List<Rule> bucket : buckets) {
            if (bucket == null) continue;
            for (Rule r : bucket) {
                if (r != null && r.isCategoryRule()) return true;
            }
        }
        return false;
    }
}
