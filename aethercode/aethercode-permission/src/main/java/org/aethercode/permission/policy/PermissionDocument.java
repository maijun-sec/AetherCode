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

package org.aethercode.permission.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.permission.Rule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R459: the on-disk policy document -- ONE reader and ONE writer.
 *
 * <p>The document is {@code <home>/.aethercode/permissions.json} (user
 * scope) or {@code <cwd>/.aethercode/permissions.json} (project
 * scope):
 *
 * <pre>
 *   {
 *     "version": 1,
 *     "rules": [ { "tool": "...", "prompt": "...", "reason": "..." } ],
 *     "preset": "strict"
 *   }
 * </pre>
 *
 * <p>Before R459 this document had TWO readers (in AetherCodeMethods and
 * in AetherCodeEngine) and TWO writers, and the two writers each
 * dropped the other one's key. The preset writer was the worse one: it
 * wrote the whole file with a single {@code Files.writeString}, so
 * choosing a preset ERASED every "always allow" rule the user had --
 * the file kept its name and its {@code version}, and simply lost its
 * {@code rules} array.
 *
 * <p>This class owns the format, so the two writers can no longer
 * disagree about it: {@link #writeRules} keeps the preset,
 * {@link #writePreset} keeps the rules. A missing or malformed file
 * reads as empty -- the document was always best-effort for the rest
 * of the engine.
 */
public final class PermissionDocument {

    /** The document's version field. */
    public static final int VERSION = 1;

    /** The file name under the {@code .aethercode} directory. */
    public static final String FILE_NAME = "permissions.json";

    /** The document's two facts: the user's rules and the preset. */
    public record Document(List<Rule> rules, String preset) {
        public Document {
            rules = rules == null ? List.of() : List.copyOf(rules);
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PermissionDocument() {}

    /** The user-scope document, or null when there is no home. */
    public static Path userDocument(Path userHome) {
        if (userHome == null) return null;
        return userHome.resolve(".aethercode").resolve(FILE_NAME);
    }

    /** The project-scope document. */
    public static Path projectDocument(Path cwd) {
        if (cwd == null) return null;
        return cwd.resolve(".aethercode").resolve(FILE_NAME);
    }

    /** Read the document; a missing or malformed file reads as empty. */
    public static Document read(Path file) {
        if (file == null || !Files.exists(file)) return new Document(List.of(), null);
        try {
            return parse(Files.readString(file));
        } catch (Exception ex) {
            // A malformed document must not abort the engine: it reads
            // as empty, exactly as it did before this class existed.
            return new Document(List.of(), null);
        }
    }

    /**
     * Parse a document body. Unlike {@link #read(Path)} this THROWS on
     * a malformed body, so a caller that wants to tell "no rules" from
     * "a file I could not read" can.
     */
    public static Document parse(String body) throws IOException {
        @SuppressWarnings("unchecked")
        Map<String, Object> raw = MAPPER.readValue(body, Map.class);
        List<Rule> rules = new ArrayList<>();
        Object arr = raw.get("rules");
        if (arr instanceof List<?> list) {
            for (Object e : list) {
                if (!(e instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) e;
                rules.add(Rule.fromMap(m));
            }
        }
        Object preset = raw.get("preset");
        return new Document(rules, preset == null ? null : preset.toString());
    }

    /** The preset the document records, or null. */
    public static String readPreset(Path file) {
        return read(file).preset();
    }

    /** Write the rules, KEEPING the preset the document records. */
    public static void writeRules(Path file, List<Rule> rules) throws IOException {
        write(file, rules, read(file).preset());
    }

    /** Write the preset, KEEPING the rules the document records. */
    public static void writePreset(Path file, String preset) throws IOException {
        write(file, read(file).rules(), preset);
    }

    /** Write both halves. */
    public static void write(Path file, List<Rule> rules, String preset) throws IOException {
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", VERSION);
        List<Map<String, Object>> arr = new ArrayList<>();
        for (Rule r : rules) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("tool", r.tool());
            entry.put("prompt", r.promptMatcher());
            entry.put("reason", r.reason());
            // ★ R477: the CATEGORY dimension is written ONLY when the
            // rule has one.  A file with no category rule keeps the
            // exact shape it had before R477, so an existing
            // permissions.json does not change shape under a client
            // that never uses the wildcard answer.
            if (r.isCategoryRule()) entry.put("category", r.category());
            arr.add(entry);
        }
        doc.put("rules", arr);
        if (preset != null && !preset.isBlank()) doc.put("preset", preset);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), doc);
    }
}
