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

import java.util.List;
import java.util.Map;

/**
 * One rule in the project / user permission settings. Mirrors the TS rules array:
 *
 * <pre>
 *   "permissions": {
 *     "allow": [{ "tool": "Bash", "prompt": "git status" }],
 *     "deny":  [{ "tool": "Bash", "prompt": "rm -rf /" }],
 *     "ask":   [{ "tool": "Bash" }]
 *   }
 * </pre>
 *
 * <p>{@code promptMatcher} is a regex that tests the tool input's relevant field. For Bash, it
 * matches the command. For FileEdit/FileWrite, it matches the path. For other tools, it is
 * unused.
 *
 * <p>★ R477: the CATEGORY dimension. ★ a rule may name a
 * {@code category} instead of a tool + prompt -- that is the
 * "allow all {@code shell.package_install}" answer the consent
 * matrix publishes.  A category rule is matched on the CATEGORY
 * alone: the tool and prompt dimensions are NOT applied to it,
 * because "all {@code npm install} calls" is exactly the set of
 * calls whose categorisation emitted that category, whatever
 * command spelling or path they used.
 *
 * <p>The two dimensions are mutually exclusive by construction:
 * {@link #isCategoryRule()} decides which one applies, and the
 * three-argument constructor keeps every pre-R477 rule on the
 * tool + prompt dimension.
 */
public record Rule(String tool, String promptMatcher, String reason, String category) {

    /** The pre-R477 shape -- a rule with no category dimension. */
    public Rule(String tool, String promptMatcher, String reason) {
        this(tool, promptMatcher, reason, null);
    }

    public boolean matchesTool(String toolName) {
        return tool != null && (tool.equals("*") || tool.equalsIgnoreCase(toolName));
    }

    public boolean matchesPrompt(String prompt) {
        if (promptMatcher == null || promptMatcher.isBlank()) return true;
        if (prompt == null) return false;
        return prompt.matches(promptMatcher);
    }

    /** ★ R477: is this a CATEGORY rule (the "all &lt;category&gt;"
     *  answer) rather than a tool + prompt rule? */
    public boolean isCategoryRule() {
        return category != null && !category.isBlank();
    }

    /** ★ R477: does the call's category set contain this rule's
     *  category?  A rule with no category matches every call (it is
     *  not a category rule). */
    public boolean matchesCategory(List<String> categories) {
        if (!isCategoryRule()) return true;
        return categories != null && categories.contains(category);
    }

    /** ★ R477: the ONE match test both the policy and the reasoner
     *  use.  A category rule matches on the category alone; every
     *  other rule matches on tool + prompt. */
    public boolean matches(String toolName, String prompt, List<String> categories) {
        if (isCategoryRule()) return matchesCategory(categories);
        return matchesTool(toolName) && matchesPrompt(prompt);
    }

    public static List<Rule> fromList(List<Map<String, Object>> raw) {
        if (raw == null) return List.of();
        return raw.stream().map(Rule::fromMap).toList();
    }

    @SuppressWarnings("unchecked")
    public static Rule fromMap(Map<String, Object> m) {
        if (m == null) return new Rule(null, null, null);
        Object p = m.get("prompt");
        Object r = m.get("reason");
        Object t = m.get("tool");
        Object c = m.get("category");
        return new Rule(
                t == null ? null : t.toString(),
                p == null ? null : p.toString(),
                r == null ? null : r.toString(),
                c == null ? null : c.toString()
        );
    }
}
