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

package org.aethercode.tasks.rpc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Phase 1.2 (T-1-18): task-level handler for the four
 * {@code grants/*} JSON-RPC methods.
 *
 * <p>This class lives in aethercode-tasks, and aethercode-protocol
 * depends on aethercode-tasks — NOT the other way round. (This
 * javadoc used to claim the opposite; the dependency direction is the
 * whole reason this class takes callbacks instead of types, so the
 * wrong direction would have led a reader to "simplify" it into a
 * cycle.) aethercode-tasks sees neither aethercode-protocol nor
 * aethercode-permission, so everything this handler needs from those
 * modules arrives as a callback.
 *
 * <p>Wire format:
 * <pre>
 *   grants/list    { scope?, category?, sessionId? } -> { grants: [...], activePreset, presets }
 *   grants/revoke  { id } -> { ok, id }
 *   grants/clear   { scope, sessionId? } -> { ok, revoked, scope }
 *   grants/setPreset { preset: "permissive"|"cautious"|"strict" }
 *                  -> { ok, preset, applied }
 * </pre>
 */
public final class GrantHandlers {

    private final Function<Map<String, Object>, Object> listAdapter;
    private final BiFunction<String, String, Integer> clearAdapter;
    private final Consumer<Map<String, Object>> revokeAdapter;
    private final PresetSource presets;

    public GrantHandlers(Function<Map<String, Object>, Object> listAdapter,
                         BiFunction<String, String, Integer> clearAdapter,
                         Consumer<Map<String, Object>> revokeAdapter,
                         PresetSource presets) {
        this.listAdapter = Objects.requireNonNull(listAdapter, "listAdapter");
        this.clearAdapter = Objects.requireNonNull(clearAdapter, "clearAdapter");
        this.revokeAdapter = Objects.requireNonNull(revokeAdapter, "revokeAdapter");
        this.presets = Objects.requireNonNull(presets, "presets");
    }

    /**
     * R459: where the preset catalogue, the preset on record and the
     * applier come from.
     *
     * <p>aethercode-tasks cannot see aethercode-permission, so the
     * catalogue (which lives there, because only the daemon can say
     * what a preset does) and the policy document (which lives there
     * too, because two readers of one file is two copies of the
     * format) arrive as callbacks.
     *
     * <p>The applier is REQUIRED and there is no constructor without
     * it: a preset that records the user's choice without installing
     * anything is a fake success, and the way to kill fake successes
     * is to make the shape that produces them impossible to build.
     */
    public interface PresetSource {
        /** The catalogue rows, in display order. */
        List<Map<String, Object>> catalogue();

        /** The preset id on record, or null when none is. */
        String active();

        /** Apply a preset; returns the daemon's answer. */
        Map<String, Object> apply(String presetId);
    }

    /** {@code grants/list}. Forwards to the existing
     *  {@code permission/list} via the {@code listAdapter};
     *  applies the optional {@code category} filter here.
     *
     *  <p>R459: the envelope carries the preset catalogue and the
     *  preset on record as well. They travel WITH the grants because
     *  they are one answer — "what does this daemon think the consent
     *  posture is" — and a client that had to ask a second question
     *  for the badge would be a client with a second truth. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> list(Object params) {
        Map<String, Object> p = asMap(params);
        Object rows = listAdapter.apply(p);
        List<Map<String, Object>> list;
        if (rows instanceof List<?> l) {
            list = (List<Map<String, Object>>) l;
        } else {
            list = List.of();
        }
        Object cat = p.get("category");
        List<Map<String, Object>> filtered;
        if (cat == null) {
            filtered = list;
        } else {
            String want = cat.toString();
            filtered = new ArrayList<>();
            for (Map<String, Object> g : list) {
                Object gc = g.get("category");
                if (gc != null && want.equals(gc.toString())) filtered.add(g);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("grants", filtered);
        out.put("activePreset", presets.active());
        out.put("presets", presets.catalogue());
        return out;
    }

    /** {@code grants/revoke}. Forwards to
     *  {@code permission/revoke} via the {@code revokeAdapter}. */
    public Map<String, Object> revoke(Object params) {
        Map<String, Object> p = asMap(params);
        revokeAdapter.accept(p);
        String id = p.get("id") == null ? "" : p.get("id").toString();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("id", id);
        return out;
    }

    /** {@code grants/clear}. Forwards to
     *  {@code permission/clear} via the {@code clearAdapter}. */
    public Map<String, Object> clear(Object params) {
        Map<String, Object> p = asMap(params);
        String scope = p.get("scope") == null ? "" : p.get("scope").toString();
        String sessionId = p.get("sessionId") == null ? "" : p.get("sessionId").toString();
        int revoked = clearAdapter.apply(scope, sessionId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("revoked", revoked);
        out.put("scope", scope);
        return out;
    }

    /** {@code grants/setPreset}. Validates the preset name against the
     *  DAEMON'S OWN catalogue and hands the work to the applier.
     *
     *  <p>R459: before this, the handler validated the name against a
     *  hard-coded switch and then wrote the preset into the policy
     *  document with a single {@code Files.writeString} — which
     *  ERASED the user's "always allow" rules, and whose preset key
     *  nothing ever read back, so the preset had no effect either.
     *  Now the name is checked against the published catalogue (a
     *  client can only produce an id the daemon published, so a
     *  second validator here would only be a copy of the one that
     *  matters) and the applier installs the preset for real. */
    public Map<String, Object> setPreset(Object params) {
        Map<String, Object> p = asMap(params);
        Object preset = p.get("preset");
        if (preset == null) {
            throw new IllegalArgumentException("preset is required");
        }
        String name = preset.toString();
        if (!isKnownPreset(name)) {
            throw new IllegalArgumentException("unknown preset: " + name);
        }
        return presets.apply(name);
    }

    /** True when the published catalogue carries this id. */
    private boolean isKnownPreset(String id) {
        for (Map<String, Object> row : presets.catalogue()) {
            Object rowId = row.get("id");
            if (rowId != null && id.equals(rowId.toString())) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object params) {
        if (params instanceof Map<?, ?> m) return (Map<String, Object>) m;
        return Map.of();
    }
}
