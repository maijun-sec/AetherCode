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
 * R444 — WHY the daemon is asking.
 *
 * <p>The daemon has carried a rule table since T-233/T-234: it knows which
 * rules fired for a call and which categories they emit. Until R444 that
 * knowledge never left the daemon — the `permission_request` payload carried
 * only `riskLevel`, so the TUI's card could say "high" and never say which
 * rule made it high.
 *
 * <p>★ THREE STATES, NOT TWO ★ the daemon publishes the fields only when it
 * classified the call, and an EMPTY list is an answer of its own:
 *
 * <ul>
 *   <li>`matchedRules` ABSENT → nobody classified this call (or the daemon
 *       predates R444) → the card shows NO explanation, because an empty
 *       "why" line would read as "no rule matched" for a call nobody
 *       looked at;</li>
 *   <li>`matchedRules` present and EMPTY → the table ran and no rule fired
 *       → "no specific rule matched" IS the answer;</li>
 *   <li>`matchedRules` present and non-empty → the rules that fired.</li>
 * </ul>
 *
 * <p>★ WHY THIS IS ITS OWN MODULE ★ a Node gate script cannot import a
 * `.tsx` component, and the rule that decides what the card shows is
 * exactly the kind of thing a gate has to pin. Same reason the deadline
 * contract lives in `permissionDeadline.ts`.
 */

/** The rule table's verdict, as it arrives on the wire. */
export interface PermissionWhy {
  /**
   * the ids of the rules that fired, in evaluation order.
   *
   * `undefined` means the daemon published no verdict at all — which is
   * NOT the same as an empty list.
   */
  matchedRules?: string[];
  /**
   * the categories the matched rules emitted.
   *
   * `undefined` when the daemon published no verdict.
   */
  categories?: string[];
}

/**
 * Read the rule table's verdict off a `permission_request` payload.
 *
 * <p>★ UNDEFINED MEANS "NOT PUBLISHED" ★ a missing field must stay
 * `undefined` — turning it into `[]` would claim "the table ran and matched
 * nothing", which is a different fact with a different sentence.
 */
export function readPermissionWhy(
  params: Record<string, unknown> | null | undefined,
): PermissionWhy {
  const matchedRules = readStringList(params?.matchedRules);
  if (matchedRules === undefined) {
    return { matchedRules: undefined, categories: undefined };
  }
  return {
    matchedRules,
    // the daemon publishes the two together; a payload with only one of
    // them is treated as "no categories" rather than as "no verdict".
    categories: readStringList(params?.categories) ?? [],
  };
}

/**
 * Read a list of strings off the wire.
 *
 * <p>`undefined` when the value is not a list at all (the field was not
 * published, or the payload is malformed). A list whose entries are ALL the
 * wrong type is ALSO `undefined`: that payload is unreadable, and an
 * unreadable payload must not be reported as "no rule matched".
 */
export function readStringList(v: unknown): string[] | undefined {
  if (!Array.isArray(v)) return undefined;
  const out = v.filter((x): x is string => typeof x === "string");
  // ★ GARBAGE IS NOT A VERDICT ★ a list of numbers is not "the table ran
  // and matched nothing" — it is a payload we cannot read.
  if (out.length === 0 && v.length > 0) return undefined;
  return out;
}

/**
 * The one-line "why" the card shows, or `null` when there is nothing to
 * say (the daemon published no verdict).
 *
 * <p>★ THE SENTENCE LIVES HERE ★ the card and any gate script must say
 * the SAME thing about the same payload — otherwise the gate pins a
 * wording the product does not use.
 */
export function permissionWhyLine(why: PermissionWhy): string | null {
  if (why.matchedRules === undefined) return null;
  if (why.matchedRules.length === 0) return "no specific rule matched";
  const rules = why.matchedRules.join(", ");
  if (why.categories && why.categories.length > 0) {
    return `${rules} (${why.categories.join(", ")})`;
  }
  return rules;
}
