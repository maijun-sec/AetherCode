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

import java.util.Locale;
import java.util.Map;

/**
 * R470 / B48: the ONE place that answers "how risky is this tool call?"
 * for the ASK path -- the level the daemon shows the user and the
 * auto-approve toggles read.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the ask path used to compute the level
 * inline, in the protocol module
 * ({@code JsonRpcPermissionPrompter.classifyRisk}), while the permission
 * vocabulary ({@link Risk}, {@link RiskCategorizer}, {@link Rule}) lived in
 * the permission module.  Two modules, two vocabularies: the ask path could
 * say {@code critical}, and the shared {@link Risk} enum could not even
 * parse that word -- {@code Risk.fromWire("critical")} threw, while the
 * desktop and the TUI both declared a four-value union that included it.
 * The level now lives here, next to the vocabulary it is expressed in.
 *
 * <p>★ WHAT IT IS NOT ★ this is the ask path's level, not the rule
 * table's.  The rule table ({@link RiskCategorizer} + {@link DefaultRules})
 * answers a different question -- "which rules fired, and what categories do
 * they emit?" -- and its per-rule severity used to drive the CONSENT
 * POLICY (auto-allow / prompt-once / always-prompt) on the
 * {@code permission/check} path, which R474 retired (the judgement
 * program that read it had no client).  R444 already made the ask path publish
 * the table's categories and matched rules as the EXPLANATION and drop the
 * table's level, so on the live path there is exactly ONE level: this one.
 *
 * <p>★ THE TWO ARE ORDERED ★ measured against the default rules, the level
 * this class returns is never LOWER than the rule table's severity for the
 * same call (the table says {@code medium} for a harmless {@code ls}, this
 * class says {@code high}; the table says {@code high} for
 * {@code rm -rf}, this class says {@code critical}).  That relation is
 * pinned by {@code ToolRiskTest}.  Unifying the two -- so that one of them
 * is the product's single answer -- changes either what the user sees or
 * what an allow grant means, so it is a product decision, not a refactor.
 */
public final class ToolRisk {

    private ToolRisk() {}

    /**
     * The risk level of one tool call, for the ask path.
     *
     * <p>Heuristic, unchanged from the implementation this class took
     * over: anything that touches a shell is at least {@code high}, and
     * {@code rm -rf} / {@code sudo} / {@code mkfs} / {@code dd} / a fork
     * bomb is {@code critical}; deletes are {@code high}; writes and edits
     * are {@code medium}; reads are {@code low}; anything else is
     * {@code medium}.
     *
     * @param toolName the tool's name (case-insensitive)
     * @param input    the tool call's arguments (may be null)
     * @return the level -- never null
     */
    public static Risk level(String toolName, Map<String, Object> input) {
        if (toolName == null) return Risk.MEDIUM;
        String n = toolName.toLowerCase(Locale.ROOT);
        Map<String, Object> args = input == null ? Map.of() : input;
        if (n.equals("bash") || n.equals("shell") || n.equals("exec") || n.equals("run_command")) {
            String cmd = String.valueOf(args.getOrDefault("command", ""));
            if (cmd.contains("rm -rf") || cmd.contains("sudo ") || cmd.contains("mkfs")
                    || cmd.contains("dd ") || cmd.contains(":(){:|:&};:")) {
                return Risk.CRITICAL;
            }
            return Risk.HIGH;
        }
        if (n.contains("delete") || n.contains("drop") || n.contains("truncate")) return Risk.HIGH;
        if (n.contains("write") || n.contains("edit") || n.contains("create") || n.contains("modify")) {
            return Risk.MEDIUM;
        }
        if (n.contains("read") || n.contains("list") || n.contains("glob") || n.contains("grep")
                || n.contains("search") || n.contains("stat") || n.contains("get")) {
            return Risk.LOW;
        }
        return Risk.MEDIUM;
    }
}
