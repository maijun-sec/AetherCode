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

package org.aethercode.permission.categorize;

import java.util.List;

/**
 * R444: the rule table's verdict for one tool call -- WITHOUT its risk
 * level.
 *
 * <p>★ WHY THE RISK LEVEL IS NOT HERE ★ the daemon's ask decision is made
 * by {@code JsonRpcPermissionPrompter.classifyRisk} (the tool-name /
 * argument heuristics that decide "must I ask the user?"). The rule table
 * ({@link RiskCategorizer} + {@link DefaultRules}) answers a DIFFERENT
 * question: <em>which rules fired, and what categories do they emit?</em>
 * Carrying both risk levels in one payload would give the renderer two
 * answers to "how risky is this?" and no way to tell which one decided the
 * ask. ⇒ the explanation travels without a risk level; the level the
 * renderer shows is the one that decided the ask.
 *
 * <p>★ WHY THIS EXISTS AT ALL ★ the rule table, its rule ids and its
 * categories have been in the engine since T-233/T-234, and the TUI even
 * has a component that renders "Matched rules" -- but the live ask path
 * never consulted the table, so the explanation had nowhere to come from:
 * the wire carried {@code tool}, {@code input}, {@code reason} and
 * {@code riskLevel}, and nothing else.
 *
 * @param categories  the categories the matched rules emitted (may be empty)
 * @param matchedRules the ids of the rules that fired, in evaluation order
 *                    (may be empty -- that is the "no specific rule
 *                    matched" case, and the renderers say so)
 */
public record RiskExplanation(List<String> categories, List<String> matchedRules) {

    /** The "nothing to explain" value. */
    public static final RiskExplanation EMPTY = new RiskExplanation(List.of(), List.of());

    public RiskExplanation {
        categories = categories == null ? List.of() : List.copyOf(categories);
        matchedRules = matchedRules == null ? List.of() : List.copyOf(matchedRules);
    }

    /**
     * The explanation part of a categorizer result. The result's own risk
     * level is deliberately dropped -- see the class comment.
     */
    public static RiskExplanation of(CategoryResult result) {
        if (result == null) {
            return EMPTY;
        }
        return new RiskExplanation(result.categories(), result.matchedRules());
    }

    /** True when no rule fired. The renderers say "no specific rule
     *  matched" rather than showing an empty list. */
    public boolean noRuleMatched() {
        return matchedRules.isEmpty();
    }
}
