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

package org.aethercode.permission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * ★ R492: WHAT A PERMISSION-AUDIT QUERY MEANS ★
 *
 * <p>The permission trail ({@link PermissionAuditLog}) was written on
 * every tool call and read back by NOTHING in the product -- so "which
 * high-risk calls did this project approve last week?" could only be
 * answered by hand, with a text editor.  This class is the ONE place
 * that says what such a question means: which rows match, in which
 * order, up to how many.
 *
 * <p>★ WHY IT IS NOT ON THE WIRE ★ the wire names of the parameters
 * live here too ({@link #fromParams(Map)}), because a parameter name
 * that is written down twice is a parameter name that drifts -- and the
 * protocol module would otherwise own one copy of the vocabulary while
 * this class owned the other.
 *
 * <p>★ THE ORDER IS NEWEST FIRST ★ a query about "last week" is a
 * question about the recent past; the trail itself is append-only, so
 * its own order is the wrong one to hand a reader.
 *
 * <p>★ A NULL FILTER MEANS "NO CONSTRAINT" ★ every filter is
 * optional, and an absent one must not silently become "match
 * nothing" -- a query that returns zero rows because a filter was
 * spelled wrong looks exactly like a query that found nothing.
 *
 * <p>★ THE LIMITS ARE CLAMPED HERE ★ {@code limit <= 0} means the
 * default and {@code limit > }{@value #MAX_LIMIT} means the maximum.
 * The cap is a property of the QUERY, not of the transport, so it
 * cannot be widened by asking a different way.
 */
public record PermissionAuditQuery(
        int limit,
        String tool,
        String decision,
        String actor,
        String risk,
        String scope,
        Long sinceMs,
        Long untilMs
) {

    /** The default number of rows a query returns. */
    public static final int DEFAULT_LIMIT = 100;

    /** The largest number of rows a query may return. */
    public static final int MAX_LIMIT = 1000;

    public PermissionAuditQuery {
        if (limit <= 0) limit = DEFAULT_LIMIT;
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        tool = blankToNull(tool);
        decision = blankToNull(decision);
        actor = blankToNull(actor);
        risk = blankToNull(risk);
        scope = blankToNull(scope);
    }

    /** The query that asks for everything (up to the default limit). */
    public static PermissionAuditQuery of() {
        return new PermissionAuditQuery(DEFAULT_LIMIT, null, null, null, null, null, null, null);
    }

    /**
     * ★ THE PARAMETER NAMES ★ read from the request as
     * {@code { limit, tool, decision, actor, risk, scope, sinceMs,
     * untilMs }}.
     *
     * <p>★ UNREADABLE VALUES ARE IGNORED, NOT ERRORS ★ a parameter
     * that is not a number is treated as absent -- a query with a
     * typo in one filter still answers the rest of the question,
     * which is friendlier than refusing to answer at all.  The
     * filters that were understood still apply.
     */
    public static PermissionAuditQuery fromParams(Map<String, Object> params) {
        if (params == null || params.isEmpty()) return of();
        int limit = intOf(params.get("limit"), DEFAULT_LIMIT);
        return new PermissionAuditQuery(
                limit,
                strOf(params.get("tool")),
                strOf(params.get("decision")),
                strOf(params.get("actor")),
                strOf(params.get("risk")),
                strOf(params.get("scope")),
                longOf(params.get("sinceMs")),
                longOf(params.get("untilMs")));
    }

    /**
     * ★ THE MATCH ★ one row against every filter.
     *
     * <p>★ THE RISK AND THE SCOPE MATCH ONLY WHEN THEY ARE KNOWN ★ a
     * row the policy decided by itself carries no risk level and no
     * scope, so a query for {@code risk=high} does not match it.  A
     * missing value is not a wildcard -- it is an absence, and the
     * query asked a question about the value.
     */
    public boolean matches(PermissionAuditLog.Entry e) {
        if (e == null) return false;
        if (tool != null && !tool.equalsIgnoreCase(nullToEmpty(e.toolName()))) return false;
        if (decision != null && !decision.equalsIgnoreCase(e.decision().name())) return false;
        if (actor != null && !actor.equalsIgnoreCase(nullToEmpty(e.actor()))) return false;
        if (risk != null && !risk.equalsIgnoreCase(nullToEmpty(e.riskLevel()))) return false;
        if (scope != null && !scope.equalsIgnoreCase(nullToEmpty(e.scope()))) return false;
        if (sinceMs != null && e.timestamp() != null
                && e.timestamp().toEpochMilli() < sinceMs) return false;
        if (untilMs != null && e.timestamp() != null
                && e.timestamp().toEpochMilli() > untilMs) return false;
        return true;
    }

    /**
     * ★ APPLY THE QUERY ★ the rows that match, newest first, capped
     * at {@link #limit()}.
     */
    public List<PermissionAuditLog.Entry> apply(List<PermissionAuditLog.Entry> entries) {
        if (entries == null || entries.isEmpty()) return List.of();
        List<PermissionAuditLog.Entry> out = new ArrayList<>(Math.min(entries.size(), limit));
        for (int i = entries.size() - 1; i >= 0 && out.size() < limit; i--) {
            PermissionAuditLog.Entry e = entries.get(i);
            if (matches(e)) out.add(e);
        }
        return Collections.unmodifiableList(out);
    }

    // ------------------------------------------------------------------
    //  helpers
    // ------------------------------------------------------------------

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String blankToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String strOf(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private static int intOf(Object o, int fallback) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static Long longOf(Object o) {
        if (o instanceof Number n) return n.longValue();
        if (o instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
