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

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * R455: 量「技能目录块」那组实测数 —— 用**本仓自己的实现**量，不是照着规则再写一遍。
 *
 * <p>★ WHY THIS CLASS EXISTS ★
 * 那组数（描述原文合计 / 截断后 / 目录块总长 / 正文合计 / 丢掉多少）被
 * 外部文档反复引用，而它**只能从一台机器上的一个样本**数出来。历史上
 * 出过一次真事故：外部那一方把本仓的 frontmatter 解析规则**用另一种语言
 * 重新写了一遍**，漏掉了 {@code parseHeader} 末支的
 * {@code rest = stripQuotes(rest)} ⇒ **同一个样本被读出两个不同的数**
 * （20,738 / 20,742），而那篇文章把后者发了出去 ⇒ ⇒
 * <b>「规则写两遍，它迟早会不一样」</b>。
 *
 * <p>⇒ 所以本仓给出**唯一的一份量法**：想复核这组数，就跑这个类，
 * 它用的是 {@link SkillRegistry} 与 {@link Frontmatter} 的**真实实现**
 * （含 {@code stripQuotes}、240 字符截断、{@code escapeXml} 五字符转义）。
 * 外部不必再写第二份解析器。
 *
 * <p>★ 口径（与目录块渲染完全一致）★
 * <ul>
 *   <li>「描述原文」= {@code SkillMeta.displayDescription()} 的长度
 *       —— 有 {@code descriptions.zh-Hans} 时取中文，否则取英文；</li>
 *   <li>「截断后」= {@code len > 240 ? substring(0, 237) + "..." : 原文}
 *       —— 与 {@code SkillRegistry.renderSystemPromptBlock} 同一句；</li>
 *   <li>「目录块总长」= {@code renderSystemPromptBlock().length()}；
 *       「正文合计」= 每个技能的 {@code getBody(name).length()} 之和。</li>
 * </ul>
 *
 * <p>★ 它量的是**样本**，不是常量 ★ 样本 = 用户层 {@code ~/.aethercode/skills/}
 * ＋ 项目层 {@code <cwd>/.aethercode/skills/} 两个根。样本里有测试残留时，
 * 这组数就不可复现 ⇒ 门禁 {@code scripts/check-skill-sample-clean.py} 盯着
 * 残留数。
 */
public final class SkillSampleMeasurement {

    private SkillSampleMeasurement() {}

    /** 目录块的外壳开销：{@code "\n\n<available_skills>\n"} + {@code "</available_skills>\n"}。 */
    public static final int BLOCK_ENVELOPE = 41;

    /** 每条技能的标签骨架：{@code "<skill>\n"} + {@code "<name></name>\n"}
     *  + {@code "<description></description>\n"} + {@code "</skill>\n"}。 */
    public static final int TAG_SKELETON = 59;

    /** 截断上限与截断前缀（与 {@code SkillRegistry.renderSystemPromptBlock} 同一组常量）。 */
    public static final int TRUNCATE_LIMIT = 240;
    public static final int TRUNCATE_PREFIX = 237;

    /** 量一个样本。返回的 map 是**有序**的，键名与本文档一致。 */
    public static Map<String, Object> measure(Path projectRoot, Path userRoot) {
        Map<String, Object> out = new LinkedHashMap<>();
        Method escape = escapeXmlMethod();

        SkillRegistry reg = new SkillRegistry(
                List.of(projectRoot), List.of(userRoot), Duration.ofSeconds(1), false);
        List<SkillRegistry.SkillMeta> all = reg.list();

        long descRaw = 0;
        long descTrunc = 0;
        long descTruncEsc = 0;
        long nameEsc = 0;
        long bodyTotal = 0;
        long fileBytesTotal = 0;
        long maxDesc = 0;
        int over = 0;
        List<String> perSkill = new ArrayList<>();

        for (SkillRegistry.SkillMeta m : all) {
            String disp = m.displayDescription();
            String truncated = disp.length() > TRUNCATE_LIMIT
                    ? disp.substring(0, TRUNCATE_PREFIX) + "..."
                    : disp;
            String escName = escapeXml(escape, m.name());
            String escDesc = escapeXml(escape, truncated);
            long body = reg.getBody(m.name()).map(String::length).orElse(0);
            long bytes = fileSize(m.path());

            descRaw += disp.length();
            descTrunc += truncated.length();
            descTruncEsc += escDesc.length();
            nameEsc += escName.length();
            bodyTotal += body;
            fileBytesTotal += bytes;
            if (disp.length() > TRUNCATE_LIMIT) {
                over++;
            }
            maxDesc = Math.max(maxDesc, disp.length());

            perSkill.add(String.format(Locale.ROOT,
                    "{\"name\":\"%s\",\"source\":\"%s\",\"descRaw\":%d,\"descTrunc\":%d,\"body\":%d}",
                    m.name(), m.source(), disp.length(), truncated.length(), body));
        }

        int n = all.size();
        long tag = (long) TAG_SKELETON * n;
        long blockReal = reg.renderSystemPromptBlock().length();
        long blockByFormula = BLOCK_ENVELOPE + tag + nameEsc + descTruncEsc;
        long lost = descRaw - descTrunc;

        out.put("n", n);
        out.put("nProject", countSkills(projectRoot));
        out.put("nUser", countSkills(userRoot));
        out.put("descRaw", descRaw);
        out.put("descTrunc", descTrunc);
        out.put("descTruncEsc", descTruncEsc);
        out.put("nameEsc", nameEsc);
        out.put("tagSkeletonTotal", tag);
        out.put("blockReal", blockReal);
        out.put("blockByFormula", blockByFormula);
        out.put("bodyTotal", bodyTotal);
        out.put("fileBytesTotal", fileBytesTotal);
        out.put("lost", lost);
        out.put("lostPct", round(100.0 * lost / descRaw));
        out.put("avgDesc", round((double) descRaw / n));
        out.put("maxDesc", maxDesc);
        out.put("over240", over);
        out.put("blockPctOfBody", round(100.0 * blockReal / bodyTotal));
        out.put("savedPct", round(100.0 * (bodyTotal - blockReal) / bodyTotal));
        out.put("tagPctOfBlock", round(100.0 * tag / blockReal));
        out.put("skills", String.join(",", perSkill));
        return out;
    }

    /** 把 {@link #measure} 的结果渲染成一行 JSON。 */
    public static String toJson(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!first) {
                sb.append(",");
            }
            first = false;
            sb.append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof String) {
                sb.append('"').append(v).append('"');
            } else {
                sb.append(v);
            }
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * 命令行入口：{@code java ... SkillSampleMeasurement [projectRoot] [userRoot]}。
     * 缺省时用 {@code <cwd>/.aethercode/skills} 与 {@code ~/.aethercode/skills}。
     */
    public static void main(String[] args) {
        Path project = args.length > 0
                ? Paths.get(args[0])
                : Paths.get("").toAbsolutePath().resolve(".aethercode").resolve("skills");
        Path user = args.length > 1
                ? Paths.get(args[1])
                : Paths.get(System.getProperty("user.home", "."))
                        .resolve(".aethercode").resolve("skills");
        System.out.println(toJson(measure(project, user)));
    }

    // ---- internals ---------------------------------------------------

    /**
     * 取回实现里那个私有的 {@code escapeXml}。
     *
     * <p>★ 为什么用反射而不是重写一遍 ★
     * 那正是出过事故的地方：规则被抄成第二份（另一种语言），两份对不上。
     * 这里宁可反射调用实现自己的那个，也不要再写一份。
     */
    private static Method escapeXmlMethod() {
        try {
            Method m = SkillRegistry.class.getDeclaredMethod("escapeXml", String.class);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "SkillRegistry.escapeXml(String) is gone -- this measurement tool "
                    + "measures the implementation, so it must not re-implement it", e);
        }
    }

    private static String escapeXml(Method m, String s) {
        try {
            return (String) m.invoke(null, s);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("escapeXml could not be invoked", e);
        }
    }

    /** 一个根下有多少个技能目录（每个目录里有一个 {@code SKILL.md}）。 */
    public static int countSkills(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return 0;
        }
        try (var dirs = Files.newDirectoryStream(root)) {
            int n = 0;
            for (Path p : dirs) {
                if (Files.isDirectory(p) && Files.isRegularFile(p.resolve("SKILL.md"))) {
                    n++;
                }
            }
            return n;
        } catch (IOException e) {
            return 0;
        }
    }

    private static long fileSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    private static double round(double d) {
        return Double.parseDouble(String.format(Locale.ROOT, "%.1f", d));
    }
}
