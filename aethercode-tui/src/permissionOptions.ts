// Copyright (c) 2026 maijun
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
//
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
// IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
// FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
// AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
// LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
// SOFTWARE.

/**
 * R477 — THE CONSENT MATRIX THE DAEMON PUBLISHES.
 *
 * <p>The daemon owns the set of ANSWERS a user may pick: the
 * `permission_request` payload carries an `options` field, and the
 * client picks one by INDEX.  Before R477 the TUI kept its own key map
 * (`DECISION_KEYS`) and the desktop kept its own list of labels — two
 * copies of one fact, and they had already drifted (the TUI had no
 * scope-aware DENY at all, and the desktop had no wildcard pair).
 *
 * <p>★ WHY THIS IS ITS OWN MODULE ★ a Node gate script cannot import a
 * `.tsx` component, and the rule that decides what the card shows is
 * exactly the kind of thing a gate has to pin.  Same reason the
 * deadline contract lives in `permissionDeadline.ts` and the "why" line
 * lives in `permissionWhy.ts`.
 *
 * <p>★ UNDEFINED MEANS "NOT PUBLISHED" ★ a daemon that predates R477
 * publishes no matrix; the card then falls back to the legacy key map.
 * A matrix that is present but UNREADABLE is ALSO undefined: a
 * half-read matrix would show the user a set of answers that is not the
 * daemon's, which is worse than no matrix at all.
 */

/** One answer the daemon published. */
export interface PermissionOption {
  /** The answer's number. The client answers with it. */
  index: number;
  /** `once` (this call only) / `standard` (remembered) / `wildcard` (the category pair). */
  kind: "once" | "standard" | "wildcard";
  /** The daemon's own label. */
  label: string;
  /** The key that picks this answer. */
  hotkey: string;
  /** What the answer remembers: `once` remembers nothing. */
  scope: "session" | "project" | "user";
  /** `allow` / `deny`. */
  decision: "allow" | "deny";
  /** The category the wildcard pair covers; null for the standard answers. */
  wildcardSubCategory?: string | null;
}

/**
 * Read the consent matrix off a `permission_request` payload.
 *
 * <p>★ ONE MALFORMED ENTRY MAKES THE WHOLE MATRIX UNREADABLE ★ the
 * answers are a SET, and a set with a hole in it is not the daemon's
 * set.  Rendering half of it would offer the user answers the daemon
 * never published.
 */
export function readPermissionOptions(
  params: Record<string, unknown> | null | undefined,
): PermissionOption[] | undefined {
  const raw = params?.options;
  if (!Array.isArray(raw)) return undefined;
  const out: PermissionOption[] = [];
  const hotkeys = new Set<string>();
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") return undefined;
    const o = entry as Record<string, unknown>;
    const index = typeof o.index === "number" ? o.index : NaN;
    const kind = o.kind;
    const label = typeof o.label === "string" ? o.label : null;
    const hotkey = typeof o.hotkey === "string" && o.hotkey.length > 0 ? o.hotkey : null;
    const scope = o.scope;
    const decision = o.decision;
    if (!Number.isInteger(index)) return undefined;
    if (kind !== "once" && kind !== "standard" && kind !== "wildcard") return undefined;
    if (label === null || hotkey === null) return undefined;
    if (scope !== "session" && scope !== "project" && scope !== "user") return undefined;
    if (decision !== "allow" && decision !== "deny") return undefined;
    // ★ TWO ANSWERS ON ONE KEY ★ the hotkey is how the user PICKS an
    // answer, so two answers sharing one leaves the second unreachable --
    // a key that looks alive and is dead.  The daemon never publishes
    // such a matrix (every answer carries its own key), and a client
    // that accepted one would offer an answer nobody can pick.
    if (hotkeys.has(hotkey)) return undefined;
    hotkeys.add(hotkey);
    const sub = typeof o.wildcardSubCategory === "string" ? o.wildcardSubCategory : null;
    out.push({ index, kind, label, hotkey, scope, decision, wildcardSubCategory: sub });
  }
  if (out.length === 0) return undefined;
  return out;
}

/**
 * The answer a key picks.
 *
 * <p>★ THE HOTKEYS ARE THE DAEMON'S ★ the TUI does not decide which key
 * means what: it asks the published list.  A daemon that publishes no
 * matrix leaves the TUI on its legacy key map.
 *
 * <p>★ THE LOOKUP IS CASE-SENSITIVE ★ the matrix's hotkeys come in
 * case-sensitive PAIRS -- {@code a} (allow once) against {@code A}
 * (allow for this session), {@code d} against {@code D},
 * {@code p} against {@code P}, {@code u} against {@code U},
 * {@code w} against {@code W}.  A case-insensitive lookup finds the
 * FIRST of each pair, so half of the published answers -- every
 * uppercase one, which is every "remember it" answer -- were
 * unreachable.  The desktop has no keys, so this only ever bit the TUI.
 */
export function findOptionByHotkey(
  options: PermissionOption[] | undefined,
  key: string,
): PermissionOption | undefined {
  if (!options || options.length === 0) return undefined;
  for (const o of options) {
    if (o.hotkey === key) return o;
  }
  return undefined;
}

/** The compact label the card shows for one answer. */
export function permissionOptionLabel(o: PermissionOption): string {
  if (o.kind === "wildcard") {
    const sub = o.wildcardSubCategory ?? "";
    return `${o.decision === "allow" ? "allow" : "deny"} all ${sub}`;
  }
  if (o.kind === "once") {
    return o.decision === "allow" ? "allow once" : "deny once";
  }
  const scope =
    o.scope === "session"
      ? "this session"
      : o.scope === "project"
        ? "this project"
        : "all projects";
  return `${o.decision === "allow" ? "allow" : "deny"} for ${scope}`;
}

/**
 * The one-line key hint the collapsed card shows.
 *
 * <p>★ BUILT FROM THE PUBLISHED ANSWERS ★ the old line was a
 * hand-written string ("A=allow T=task P=project U=user M=auto D=deny
 * N=never") that named answers the daemon never published — and the
 * answers it DID publish (the scope-aware denies, the wildcard pair)
 * were missing from it.  The line is now a VIEW of the published
 * matrix.
 */
export function permissionOptionLine(options: PermissionOption[] | undefined): string | null {
  if (!options || options.length === 0) return null;
  return options.map((o) => `${o.hotkey}=${permissionOptionLabel(o)}`).join(" ");
}
