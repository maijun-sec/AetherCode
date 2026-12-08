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

import org.aethercode.permission.categorize.CategoryResult;
import org.aethercode.permission.grants.GrantDecision;
import org.aethercode.permission.grants.GrantScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * T-251 / spec.md §3.3 / design.md §3.4: build the 10-option
 * consent matrix the {@code ConsentPrompt} renders.
 *
 * <pre>
 *   1. Allow (this once)
 *   2. Deny (this once)
 *   3. Allow for the rest of this session
 *   4. Deny for the rest of this session
 *   5. Allow for this project, future sessions
 *   6. Deny for this project, future sessions
 *   7. Allow for me, in all projects
 *   8. Deny for me, in all projects
 *   9. Allow all {@code <sub-category>} (this project)   [wildcard]
 *  10. Deny all {@code <sub-category>} (this project)    [wildcard]
 * </pre>
 *
 * <p>The wildcard pair is only present when the categorizer
 * emitted a sub-category. For a "read_file" call there is no
 * sub-category, so the matrix is only 8 options long and the
 * TUI/disktop hides options 9-10.
 *
 * <p>The 2 category-specific options are the "wildcard" pair
 * from design.md §3.4 ("8 standard + 2 category-specific").
 * The wildcard sub-category is the MOST SPECIFIC category the
 * categoriser emitted (the LAST one -- the rule table emits the
 * broad category first), e.g. {@code shell.package_install} for an
 * {@code npm install} call. Future calls whose categorisation
 * includes the same sub-category will hit the wildcard grant
 * instead of prompting again.
 */
public final class ConsentOptionMatrix {

    private ConsentOptionMatrix() {}

    /** Build the matrix for {@code cat}. The {@code projectId}
     *  is used in the "for this project" label so the TUI can
     *  render a friendly project name (e.g. "this repo"
     *  vs the raw id). */
    public static List<ConsentOption> build(CategoryResult cat, String projectId) {
        Objects.requireNonNull(cat, "cat");
        List<ConsentOption> out = new ArrayList<>(10);

        // 1-2: ONCE
        out.add(new ConsentOption(
                1, OptionKind.ONCE,
                "Allow (this once)",
                "a",
                GrantScope.SESSION,
                GrantDecision.ALLOW,
                null));
        out.add(new ConsentOption(
                2, OptionKind.ONCE,
                "Deny (this once)",
                "d",
                GrantScope.SESSION,
                GrantDecision.DENY,
                null));

        // 3-4: SESSION
        out.add(new ConsentOption(
                3, OptionKind.STANDARD,
                "Allow for the rest of this session",
                "A",
                GrantScope.SESSION,
                GrantDecision.ALLOW,
                null));
        out.add(new ConsentOption(
                4, OptionKind.STANDARD,
                "Deny for the rest of this session",
                "D",
                GrantScope.SESSION,
                GrantDecision.DENY,
                null));

        // 5-6: PROJECT
        String projectLabel = "this project"
                + (projectId == null || projectId.isBlank() ? "" : " (" + projectId + ")");
        out.add(new ConsentOption(
                5, OptionKind.STANDARD,
                "Allow for " + projectLabel + ", future sessions",
                "p",
                GrantScope.PROJECT,
                GrantDecision.ALLOW,
                null));
        out.add(new ConsentOption(
                6, OptionKind.STANDARD,
                "Deny for " + projectLabel + ", future sessions",
                "P",
                GrantScope.PROJECT,
                GrantDecision.DENY,
                null));

        // 7-8: USER
        out.add(new ConsentOption(
                7, OptionKind.STANDARD,
                "Allow for me, in all projects",
                "u",
                GrantScope.USER,
                GrantDecision.ALLOW,
                null));
        out.add(new ConsentOption(
                8, OptionKind.STANDARD,
                "Deny for me, in all projects",
                "U",
                GrantScope.USER,
                GrantDecision.DENY,
                null));

        // 9-10: WILDCARD (project scope, sub-category scoped)
        // Only emitted when the categorizer produced at least
        // one category.
        Optional<String> sub = wildcardCategory(cat);
        if (sub.isPresent()) {
            String subCategory = sub.get();
            out.add(new ConsentOption(
                    9, OptionKind.WILDCARD,
                    "Allow all " + subCategory + " (" + projectLabel + ")",
                    "w",
                    GrantScope.PROJECT,
                    GrantDecision.ALLOW,
                    subCategory));
            out.add(new ConsentOption(
                    10, OptionKind.WILDCARD,
                    "Deny all " + subCategory + " (" + projectLabel + ")",
                    "W",
                    GrantScope.PROJECT,
                    GrantDecision.DENY,
                    subCategory));
        }

        return out;
    }

    /**
     * ★ R477: the WILDCARD'S SUBJECT ★ the LAST category the
     * categoriser emitted -- and the rule table's convention is that
     * every rule emits its BROAD category first and its SPECIFIC one
     * after ({@code shell.command} then {@code shell.package_install},
     * {@code file.write} then {@code file.overwrite_existing}).
     *
     * <p>★ THIS USED TO BE THE FIRST CATEGORY ★ and the first one is
     * the BROAD one, so the wildcard used to be "allow all
     * shell.command" -- every bash command, not every package install.
     * The class's own javadoc already promised the specific one
     * ("shell.package_install for an npm install call"), so the code
     * contradicted the promise it shipped with.
     */
    private static Optional<String> wildcardCategory(CategoryResult cat) {
        if (cat == null || cat.categories().isEmpty()) return Optional.empty();
        return Optional.of(cat.categories().get(cat.categories().size() - 1));
    }

    /**
     * ★ R477: THE WIRE SHAPE ★ the matrix travels to the clients as
     * the {@code options} field of the {@code permission_request}
     * notification, and this method is the ONE place that decides
     * what an option looks like on the wire.
     *
     * <p>★ WHY THE DAEMON OWNS IT ★ before R477 each renderer kept
     * its own list of the ten answers -- the desktop had eight
     * hard-coded English labels plus a hand-written wildcard pair,
     * the TUI had a key map of its own.  Two lists of the same
     * answers drift: the desktop's "allow for this project" and the
     * TUI's {@code p} were the same answer written down twice, and
     * nothing said so.  Now the daemon publishes the answers and a
     * renderer may only choose the WORDS it shows for them.
     *
     * <p>Each entry carries:
     * <ul>
     *   <li>{@code index} -- the option's number (1..10); the client
     *       answers with it, so the daemon knows WHICH answer the
     *       user picked;</li>
     *   <li>{@code kind} -- {@code once} / {@code standard} /
     *       {@code wildcard};</li>
     *   <li>{@code label} -- the daemon's own English label (a
     *       renderer may translate it; it may not invent a
     *       different SET of answers);</li>
     *   <li>{@code hotkey} -- the key that picks this answer;</li>
     *   <li>{@code scope} -- {@code session} / {@code project} /
     *       {@code user} -- what the answer remembers;</li>
     *   <li>{@code decision} -- {@code allow} / {@code deny};</li>
     *   <li>{@code wildcardSubCategory} -- the category the
     *       wildcard pair covers (null for the standard options).</li>
     * </ul>
     */
    public static List<Map<String, Object>> toWire(List<ConsentOption> options) {
        List<Map<String, Object>> out = new ArrayList<>(options == null ? 0 : options.size());
        if (options == null) return out;
        for (ConsentOption o : options) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("index", o.index());
            m.put("kind", o.kind().name().toLowerCase(Locale.ROOT));
            m.put("label", o.label());
            m.put("hotkey", o.hotkey());
            m.put("scope", o.scope() == null ? null : o.scope().wire());
            m.put("decision", o.decision().wire());
            m.put("wildcardSubCategory", o.wildcardSubCategory());
            out.add(m);
        }
        return out;
    }
}
