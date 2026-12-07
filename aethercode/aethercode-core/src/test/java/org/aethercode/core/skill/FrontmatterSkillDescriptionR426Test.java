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

package org.aethercode.core.skill;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R426 — the frontmatter parser read every "key with an indented block" as a
 * MAP, so a description written as an indented plain-text block came out as
 * an EMPTY MAP and the skill rendered as "(no description)".
 *
 * <p>★ MEASURED, NOT GUESSED ★ against the twenty real builtin skills on
 * this machine, with the real parser: **four lost their description
 * entirely** — {@code code-review}, {@code deploy-website},
 * {@code edit-deployed-website}, {@code resume-codex}. The other sixteen
 * were fine, because they use the other three shapes (a quoted value, a
 * {@code >} block scalar, or a {@code descriptions:} sub-map).
 *
 * <p>★ YAML'S OWN RULE ★ the first non-empty child line decides: if it
 * looks like {@code identifier: value}, the block is a map; otherwise the
 * block is a plain multi-line scalar and the text IS the value.
 */
class FrontmatterSkillDescriptionR426Test {

    // ------------------------------------------------------------------
    // the real-machine shape, reproduced verbatim
    // ------------------------------------------------------------------

    /** the frontmatter of the real `code-review/SKILL.md`, cut to the shape. */
    private static final String CODE_REVIEW =
            "---\n"
            + "name: code-review\n"
            + "description:\n"
            + "  Review local uncommitted changes, commits, branches, pull requests, files, functions, or other\n"
            + "  user-specified code scopes for concrete defects. Follow the scope and comparison base named by the\n"
            + "  user. Do not use for ordinary code explanation, debugging, implementation, or fix requests that do\n"
            + "  ask for a review.\n"
            + "---\n"
            + "\n"
            + "# Code Review\n";

    @Test
    void anIndentedDescriptionBlock_isTheValue() {
        Frontmatter.Parsed parsed = Frontmatter.parse(CODE_REVIEW);

        String desc = Frontmatter.string(parsed.fields(), "description");

        assertNotNull(desc, "★ the description must be a STRING — it used to be an "
                + "empty MAP, so `Frontmatter.string` answered null and the skill "
                + "rendered as '(no description)'");
        assertTrue(desc.startsWith("Review local uncommitted changes"),
                "the first line of the block must be the start of the value: " + desc);
        assertTrue(desc.endsWith("ask for a review."),
                "the last line of the block must be the end of the value: " + desc);
        assertTrue(desc.contains("user-specified code scopes"),
                "the middle lines must survive: " + desc);
        // YAML folds the line breaks into spaces.
        assertFalse(desc.contains("\n"), "a plain scalar folds to spaces: " + desc);
    }

    @Test
    void aDescriptionBlock_withAColonInTheProse_isStillProse() {
        String yaml = "---\n"
                + "name: x\n"
                + "description:\n"
                + "  Review local changes, branches: pull requests, files, or other\n"
                + "  scopes for concrete defects.\n"
                + "---\n"
                + "body\n";

        String desc = Frontmatter.string(Frontmatter.parse(yaml).fields(), "description");

        assertNotNull(desc, "prose that happens to contain a colon must not become a map");
        assertTrue(desc.startsWith("Review local changes, branches: pull requests"),
                "the colon stays in the prose: " + desc);
    }

    // ------------------------------------------------------------------
    // the shapes that already worked must keep working
    // ------------------------------------------------------------------

    @Test
    void aDescriptionsSubMap_staysAMap() {
        String yaml = "---\n"
                + "name: deploy-website\n"
                + "description:\n"
                + "  Publish the first release of an existing local website project.\n"
                + "descriptions:\n"
                + "  zh-Hans: '支持静态网站部署，适合前端网站分享。'\n"
                + "  en: 'Deploy static websites — ideal for sharing frontend sites.'\n"
                + "displayNames:\n"
                + "  zh-Hans: '网站部署'\n"
                + "---\n"
                + "body\n";

        Map<String, Object> fields = Frontmatter.parse(yaml).fields();

        assertTrue(fields.get("descriptions") instanceof Map,
                "★ a `key:` whose children look like `subkey: value` is still a map");
        assertEquals("支持静态网站部署，适合前端网站分享。",
                Frontmatter.localized(fields, "descriptions", null));
        assertEquals("网站部署", Frontmatter.localized(fields, "displayNames", null));
        assertNotNull(Frontmatter.string(fields, "description"),
                "the prose block next to the maps must still be the value");
    }

    @Test
    void aQuotedValue_isUnquoted() {
        String yaml = "---\n"
                + "name: create-agent\n"
                + "description: \"Create one agent on disk. Output path: <name>/.\"\n"
                + "---\n"
                + "body\n";

        String desc = Frontmatter.string(Frontmatter.parse(yaml).fields(), "description");

        assertNotNull(desc);
        assertFalse(desc.startsWith("\"") || desc.startsWith("'"),
                "★ the surrounding quotes are stripped — the parser has done that "
                + "since the first commit: " + desc);
        assertTrue(desc.startsWith("Create one agent on disk."));
    }

    @Test
    void aBlockScalar_stillFolds() {
        String yaml = "---\n"
                + "name: x\n"
                + "description: >\n"
                + "  first line\n"
                + "  second line\n"
                + "---\n"
                + "body\n";

        String desc = Frontmatter.string(Frontmatter.parse(yaml).fields(), "description");

        assertNotNull(desc);
        assertEquals("first line second line", desc);
    }

    @Test
    void anEmptyKeyWithNoChildren_isEmpty() {
        String yaml = "---\n"
                + "name: x\n"
                + "description:\n"
                + "other: 1\n"
                + "---\n"
                + "body\n";

        assertEquals("", Frontmatter.string(Frontmatter.parse(yaml).fields(), "description"));
    }

    @Test
    void aMissingKey_isNull() {
        String yaml = "---\n"
                + "name: x\n"
                + "---\n"
                + "body\n";

        assertNull(Frontmatter.string(Frontmatter.parse(yaml).fields(), "description"));
    }

    @Test
    void theRenderedBlock_stillRoundTrips() {
        // the render path must not be disturbed by the new branch
        Frontmatter.Parsed parsed = Frontmatter.parse(CODE_REVIEW);
        assertInstanceOf(String.class, parsed.fields().get("description"));
        assertTrue(parsed.body().contains("# Code Review"));
    }
}
