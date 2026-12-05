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

package org.aethercode.core.tool;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * a registry of {@link Tool}s. The catalog answers "which tools are
 * available, what do they look like, how do I find one by name or by
 * capability predicate?" — the per-call lifecycle (what runs AROUND
 * a call) is the hook system's job, and there is exactly ONE hook
 * system: {@code org.aethercode.hooks.Hook} in
 * {@code aethercode-hooks}. The legacy {@code core.tool.ToolHook}
 * mechanism was removed in R419v.
 */
public class ToolCatalog {

    public record Entry(Tool tool, String category, boolean deprecated) {
        public Entry(Tool tool) { this(tool, "general", false); }
        public Entry(Tool tool, String category) { this(tool, category, false); }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final List<Predicate<Tool>> filters = new CopyOnWriteArrayList<>();

    public ToolCatalog register(Tool tool) {
        return register(tool, "general", false);
    }

    public ToolCatalog register(Tool tool, String category) {
        return register(tool, category, false);
    }

    public ToolCatalog register(Tool tool, String category, boolean deprecated) {
        Objects.requireNonNull(tool, "tool");
        if (tool.name() == null || tool.name().isBlank()) throw new IllegalArgumentException("tool name required");
        entries.put(tool.name(), new Entry(tool, category, deprecated));
        return this;
    }

    public ToolCatalog unregister(String name) {
        entries.remove(name);
        return this;
    }

    public Optional<Tool> get(String name) {
        if (name == null) return Optional.empty();
        Entry e = entries.get(name);
        return e == null ? Optional.empty() : Optional.of(e.tool());
    }

    public Optional<Entry> getEntry(String name) {
        if (name == null) return Optional.empty();
        return Optional.ofNullable(entries.get(name));
    }

    public boolean contains(String name) {
        return name != null && entries.containsKey(name);
    }

    public List<Tool> all() {
        List<Tool> out = new ArrayList<>();
        for (Entry e : entries.values()) out.add(e.tool());
        return out;
    }

    public List<Entry> allEntries() { return List.copyOf(entries.values()); }

    public List<Tool> byCategory(String category) {
        List<Tool> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (e.category().equals(category)) out.add(e.tool());
        }
        return out;
    }

    public List<String> categories() {
        List<String> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (!out.contains(e.category())) out.add(e.category());
        }
        return out;
    }

    public ToolCatalog addFilter(Predicate<Tool> filter) {
        if (filter != null) filters.add(filter);
        return this;
    }

    public List<Tool> applyFilters() {
        if (filters.isEmpty()) return all();
        List<Tool> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            boolean ok = true;
            for (Predicate<Tool> f : filters) {
                if (!f.test(e.tool())) { ok = false; break; }
            }
            if (ok) out.add(e.tool());
        }
        return out;
    }

    public int size() { return entries.size(); }

    public void clear() { entries.clear(); }

    /** register all from a collection. */
    public ToolCatalog registerAll(Collection<Tool> tools) {
        for (Tool t : tools) register(t);
        return this;
    }

    /** get a tool by its name, with a typed cast. */
    @SuppressWarnings("unchecked")
    public <T extends Tool> Optional<T> getAs(String name, Class<T> type) {
        if (name == null || type == null) return Optional.empty();
        Entry e = entries.get(name);
        if (e == null) return Optional.empty();
        if (!type.isInstance(e.tool())) return Optional.empty();
        return Optional.of((T) e.tool());
    }
}
