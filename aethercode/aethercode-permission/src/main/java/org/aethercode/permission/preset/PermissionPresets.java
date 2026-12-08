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

package org.aethercode.permission.preset;

import org.aethercode.permission.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * R459: the permission-preset catalogue -- the ONE copy of it.
 *
 * <p>Before R459 the catalogue lived in the TUI's
 * {@code components/permissions/PresetSelector.tsx} as a hand-written
 * array, and the desktop kept a second copy in {@code rpc/types.ts}.
 * Neither copy named a tool the product has: the TUI's said
 * {@code fs.read} / {@code fs.glob} / {@code search.*} /
 * {@code shell.command.*} / {@code fs.write}, which are not tool names
 * at all. The daemon is the only place that can say what a preset
 * actually does, so the catalogue lives here and is published over
 * {@code grants/list}.
 *
 * <p>A preset is a TEMPLATE, not a stored rule set: its rules are
 * derived from the id every time it is applied (at daemon start, and
 * when the user picks one). That is what lets the user's own
 * "always allow" rules and the chosen preset share one policy document
 * without either one overwriting the other.
 *
 * <p>The tool names below are the product's real tool names -- the
 * {@code NAME} constants of the tools in aethercode-tools:
 * {@code file_read}, {@code glob}, {@code grep}, {@code bash},
 * {@code file_write}, {@code file_edit}, {@code notebook_edit}.
 */
public final class PermissionPresets {

    /** The permissive preset: reading and searching never ask. */
    public static final String PERMISSIVE = "permissive";

    /** The cautious preset: reading and globbing never ask. */
    public static final String CAUTIOUS = "cautious";

    /** The strict preset: the shell and the file writers are denied. */
    public static final String STRICT = "strict";

    /**
     * Prefix of the {@link Rule#reason()} that the preset's own rules
     * carry. It is how the rules of the preset that was active before
     * are told apart from the user's own rules when the user switches
     * to another preset: the old preset's rules are removed by this
     * marker, the user's rules are never touched.
     */
    public static final String RULE_REASON_PREFIX = "R459 preset: ";

    /** One rule of a preset: a tool name and what to do with it. */
    public record RuleSpec(String tool, String decision) {
        public RuleSpec {
            if (tool == null || tool.isBlank()) {
                throw new IllegalArgumentException("preset rule needs a tool");
            }
            if (!"allow".equals(decision) && !"deny".equals(decision)) {
                throw new IllegalArgumentException(
                        "preset rule decision must be allow or deny: " + decision);
            }
        }
    }

    /** One preset: an id, a summary, and the rules it installs. */
    public record Definition(String id, String summary, List<RuleSpec> rules) {
        public Definition {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    private static final List<Definition> CATALOGUE = List.of(
            new Definition(PERMISSIVE,
                    "reading and searching never ask; everything else asks",
                    List.of(
                            new RuleSpec("file_read", "allow"),
                            new RuleSpec("glob", "allow"),
                            new RuleSpec("grep", "allow"))),
            new Definition(CAUTIOUS,
                    "reading and globbing never ask; everything else asks",
                    List.of(
                            new RuleSpec("file_read", "allow"),
                            new RuleSpec("glob", "allow"))),
            new Definition(STRICT,
                    "the shell and the file writers are denied until you allow them",
                    List.of(
                            new RuleSpec("bash", "deny"),
                            new RuleSpec("file_write", "deny"),
                            new RuleSpec("file_edit", "deny"),
                            new RuleSpec("notebook_edit", "deny"))));

    private PermissionPresets() {}

    /** The catalogue, in display order. */
    public static List<Definition> catalogue() {
        return CATALOGUE;
    }

    /** The ids the daemon accepts. */
    public static List<String> ids() {
        return CATALOGUE.stream().map(Definition::id).toList();
    }

    /** Look one up; empty when the id is not one of ours. */
    public static Optional<Definition> byId(String id) {
        if (id == null) return Optional.empty();
        for (Definition d : CATALOGUE) {
            if (d.id().equals(id)) return Optional.of(d);
        }
        return Optional.empty();
    }

    /**
     * The {@link Rule}s a preset installs, ready to be handed to the
     * policy. Every rule carries {@link #RULE_REASON_PREFIX} plus the
     * preset id, so the rules of the preset that was active before can
     * be removed when the user picks another one.
     */
    public static List<Rule> rulesFor(String id) {
        Optional<Definition> def = byId(id);
        if (def.isEmpty()) return List.of();
        List<Rule> out = new ArrayList<>();
        for (RuleSpec spec : def.get().rules()) {
            out.add(new Rule(spec.tool(), null, RULE_REASON_PREFIX + def.get().id()));
        }
        return out;
    }

    /**
     * True when the rule was installed by a preset -- i.e. it may be
     * removed when the user switches to another preset. The user's own
     * rules never carry the marker, so they are never removed.
     */
    public static boolean isPresetRule(Rule rule) {
        return rule != null
                && rule.reason() != null
                && rule.reason().startsWith(RULE_REASON_PREFIX);
    }

    /**
     * The decision a preset rule asks for ("allow" / "deny").
     *
     * <p>The rule itself only carries the preset id, so the decision
     * is read back from the CATALOGUE -- the same entry the rule was
     * built from. Reading it out of the reason string instead would be
     * a second copy of the catalogue, and a second copy is what
     * drifts: the reason says which preset, not what the preset does.
     */
    public static String decisionOf(Rule rule) {
        if (rule == null || rule.reason() == null) return "allow";
        String reason = rule.reason();
        if (!reason.startsWith(RULE_REASON_PREFIX)) return "allow";
        String id = reason.substring(RULE_REASON_PREFIX.length()).trim();
        Optional<Definition> def = byId(id);
        if (def.isEmpty()) return "allow";
        for (RuleSpec spec : def.get().rules()) {
            if (spec.tool().equals(rule.tool())) return spec.decision();
        }
        return "allow";
    }
}
