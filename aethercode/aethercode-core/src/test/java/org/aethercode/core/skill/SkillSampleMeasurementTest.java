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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.skill;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R455 — pins the arithmetic of {@link SkillSampleMeasurement}, the ONE way
 * this repository measures the "skill directory block" numbers.
 *
 * <p>★ WHY A PIN ★ those numbers are quoted by documents outside this
 * repository, and the sample they are measured on is a machine's filesystem
 * state.  A number nobody can recompute is a number that lies — so the tool
 * itself is pinned here: it must agree with the implementation it measures,
 * and the implementation's own decomposition must hold.
 *
 * <p>★ THE DECOMPOSITION ★ the directory block is
 * {@code 41} (the {@code <available_skills>} envelope) {@code + 59 * N}
 * (the per-skill tag skeleton) {@code + escaped names}
 * {@code + escaped descriptions}.  The tool derives that from the renderer
 * and from the implementation's own {@code escapeXml}; the pin asserts the
 * two agree — that is the property a re-implementation gets wrong.
 */
class SkillSampleMeasurementTest {

    private static String skill(String name, String description, String body) {
        return "---\n"
                + "name: " + name + "\n"
                + "description: " + description + "\n"
                + "---\n"
                + body + "\n";
    }

    private static void writeSkill(Path root, String dir, String content) throws IOException {
        Path d = root.resolve(dir);
        Files.createDirectories(d);
        Files.writeString(d.resolve("SKILL.md"), content, StandardCharsets.UTF_8);
    }

    @Test
    void theMeasurementAgreesWithTheImplementation(@TempDir Path tmp) throws IOException {
        String shortDesc = "A short description.";
        String longDesc = "L".repeat(300);
        writeSkill(tmp, "alpha", skill("alpha", shortDesc, "alpha body"));
        writeSkill(tmp, "beta", skill("beta", longDesc, "beta body"));

        Map<String, Object> m = SkillSampleMeasurement.measure(tmp, tmp.resolve("no-such-root"));

        assertEquals(2, m.get("n"), "two skill directories were written");
        assertEquals(2, m.get("nProject"), "both live in the project tier");
        assertEquals(0, m.get("nUser"), "the user tier root does not exist");

        long descRaw = shortDesc.length() + longDesc.length();
        assertEquals(descRaw, m.get("descRaw"), "the raw descriptions are counted as they are");
        assertEquals(1, m.get("over240"), "only the long description crosses the limit");
        assertEquals((long) longDesc.length(), m.get("maxDesc"));

        long descTrunc = shortDesc.length() + SkillSampleMeasurement.TRUNCATE_LIMIT;
        assertEquals(descTrunc, m.get("descTrunc"),
                "a truncated description is exactly TRUNCATE_LIMIT long (237 + \"...\")");
        assertEquals(descRaw - descTrunc, m.get("lost"),
                "the lost characters are the raw total minus the truncated total");

        long bodyTotal = "alpha body\n".length() + "beta body\n".length();
        assertEquals(bodyTotal, m.get("bodyTotal"), "the bodies are counted after the frontmatter");

        assertEquals(m.get("blockReal"), m.get("blockByFormula"),
                "the rendered block must equal envelope + tag skeleton + escaped names "
                + "+ escaped descriptions");
        assertEquals(
                SkillSampleMeasurement.BLOCK_ENVELOPE
                        + (long) SkillSampleMeasurement.TAG_SKELETON * 2
                        + (long) m.get("nameEsc")
                        + (long) m.get("descTruncEsc"),
                m.get("blockReal"),
                "the block is the envelope plus the per-skill skeleton plus the escaped payloads");
    }

    @Test
    void anEmptySampleMeasuresZeroWithoutDividingByZero(@TempDir Path tmp) {
        Map<String, Object> m = SkillSampleMeasurement.measure(tmp.resolve("none"), tmp.resolve("none"));

        assertEquals(0, m.get("n"), "no skill directory means no skill");
        assertEquals(0L, m.get("blockReal"), "an empty registry renders the empty string");
        assertTrue(SkillSampleMeasurement.toJson(m).startsWith("{"),
                "the JSON rendering must still be well formed for an empty sample");
    }
}
