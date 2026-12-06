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

package org.aethercode.tools.file;

import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Recursive text search. Mirrors the TS {@code GrepTool} but with a Java regex instead of
 * ripgrep. Returns matches as {@code path:line:content} lines, sorted, capped at 200.
 */
public class GrepTool {

    public static final String NAME = "grep";
    public static final int MAX_RESULTS = 200;

    public static Tool build() {
        var props = new LinkedHashMap<String, Map<String, Object>>();
        props.put("pattern",     Tools.stringProp("Java regular expression."));
        props.put("base_dir",    Tools.stringProp("Optional base directory. Defaults to the working directory."));
        props.put("include",     Tools.stringProp("Optional file glob to include, e.g. '*.java'."));
        props.put("max_results", Tools.intProp("Optional cap. Defaults to " + MAX_RESULTS + "."));
        Map<String, Object> schema = Tools.objectSchema(props, "pattern");
        return Tools.build(new ToolDef(
                NAME,
                "Recursively grep a directory for a regex. Returns path:line:content. " +
                        "Cap " + MAX_RESULTS + " by default.",
                schema,
                (input, ctx) -> CompletableFuture.completedFuture(call(input, ctx))
        ));
    }

    public static Tool.ToolResult call(Map<String, Object> input, Tool.CallContext ctx) {
        String pattern = (String) input.get("pattern");
        if (pattern == null || pattern.isBlank()) {
            return Tool.ToolResult.error("pattern is required");
        }
        Path base = input.containsKey("base_dir") && input.get("base_dir") != null
                ? org.aethercode.core.scope.SessionPaths.resolve(
                        (String) input.get("base_dir"),
                        org.aethercode.core.scope.SessionPaths.cwdOf(ctx))
                : org.aethercode.core.scope.SessionPaths.cwdOf(ctx);
        int cap = input.get("max_results") instanceof Number n ? n.intValue() : MAX_RESULTS;
        String include = (String) input.get("include");
        // ★ R416: THE READ SCOPE ★ this tool had NO boundary check at
        // all: `base_dir` could point anywhere on the filesystem, so
        // the model could search the whole disk (R415's K8: globbing
        // upward for a pom.xml and finding the bench harness itself).
        // The tree is the boundary for reads too.
        if (base == null) {
            return Tool.ToolResult.error("base_dir is not a valid path");
        }
        org.aethercode.core.scope.ScopeDecision scope =
                org.aethercode.core.scope.ReadScope.fromContext(ctx).check(base);
        if (!scope.allowed()) {
            return Tool.ToolResult.error(scope.message());
        }
        java.nio.file.PathMatcher includeMatcher = include == null
                ? null
                : base.getFileSystem().getPathMatcher("glob:" + include);

        Pattern compiled;
        try {
            compiled = Pattern.compile(pattern);
        } catch (Exception e) {
            return Tool.ToolResult.error("invalid regex: " + e.getMessage());
        }

        if (!Files.isDirectory(base)) {
            return Tool.ToolResult.error("base_dir is not a directory: " + base);
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        try (Stream<Path> walk = Files.walk(base)) {
            Iterable<Path> it = walk::iterator;
            outer:
            for (Path p : (Iterable<Path>) () -> walk.iterator()) {
                if (!Files.isRegularFile(p)) continue;
                if (includeMatcher != null) {
                    String name = p.getFileName().toString();
                    if (!includeMatcher.matches(Path.of(name))) continue;
                }
                List<String> lines;
                try {
                    lines = Files.readAllLines(p, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    continue; // skip unreadable
                }
                for (int i = 0; i < lines.size(); i++) {
                    if (compiled.matcher(lines.get(i)).find()) {
                        if (count >= cap) {
                            sb.append("… (cap reached)\n");
                            break outer;
                        }
                        sb.append(base.relativize(p)).append(":").append(i + 1).append(":").append(lines.get(i)).append('\n');
                        count++;
                    }
                }
            }
        } catch (IOException e) {
            return Tool.ToolResult.error("grep failed: " + e.getMessage());
        }
        if (count == 0) return Tool.ToolResult.of("(no matches)\n");
        return Tool.ToolResult.of(sb.toString());
    }

    public static boolean isReadOnly(Map<String, Object> input) { return true; }
    public static boolean isConcurrencySafe(Map<String, Object> input) { return true; }
}
