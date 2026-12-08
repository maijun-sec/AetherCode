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
 * R482: the reader for the daemon's PROFILE catalogue.
 *
 * ## The gap this module was born from
 *
 * The daemon owns the profile registry (`ProfileRegistry` in
 * aethercode-core) and PUBLISHES it in two places:
 *
 *   - `getState` carries `profiles` (the wire description of every
 *     profile: `name` / `label` / `description`) beside `profileOverride`
 *     (the override in force; null = "let the intent classifier decide");
 *   - `setProfile` answers with `profile` (the override it applied, null
 *     for auto) and the same `profiles` catalogue.
 *
 * The TUI had NO reader for either.  `setProfile` had **zero** occurrences
 * in the whole TUI source tree, and `profiles` had zero too -- so the
 * profile override was a feature only the desktop had, even though the
 * daemon serves `setProfile` on BOTH transports and the desktop has been
 * driving it since R401.
 *
 * ⇒ A feature one renderer has and the other does not is not a feature of
 * the product; it is a feature of that renderer.  §7.2 row 10 of the gap
 * register is exactly this, and it sat open while the daemon grew the
 * registry from five profiles to nine.
 *
 * ## The rule
 *
 * ★ THE CATALOGUE IS THE DAEMON'S ★
 *
 * This module READS the daemon's answer; it does not translate the row
 * into a client-shaped record, because a translation is a second
 * vocabulary -- and a second vocabulary is where the two sides drift.
 * The rows keep the daemon's field names (`name` / `label` /
 * `description`).
 *
 * The `label` and the `description` are the daemon's OWN copy, published
 * so that a renderer never has to invent one: the daemon's labels are
 * Chinese ("写代码" / "定位问题" / "查资料"), and a client that wrote its
 * own English list would be a list the daemon never agreed to.
 *
 * ## The one row the daemon does NOT publish
 *
 * `AUTO_PROFILE` -- "hand the decision back to the intent classifier" --
 * is not a profile, it is the ABSENCE of an override, so the daemon's
 * catalogue does not contain it.  But `setProfile` NAMES it: `"auto"`
 * (or a blank value) means "no override".  So the picker needs a row
 * for it, and its copy lives HERE, once, so the two renderers cannot
 * word it differently.
 *
 * `scripts/test/r482-profile-picker.test.mjs` holds this module against
 * the daemon's SOURCE, in both directions.
 */

/**
 * The wire field names of a profile ROW, in ONE place.
 *
 * <p>The daemon's profile row (`ProfileRegistry.describeAll`) is
 * `{ name, label, description }`.
 */
export const PROFILE_WIRE_FIELDS = {
  name: "name",
  label: "label",
  description: "description",
} as const;

/**
 * The keys the daemon publishes the CATALOGUE and the OVERRIDE under.
 *
 * <p>`profiles` is the catalogue; `profileOverride` is the override in
 * force in `getState`, and `profile` is the same fact in `setProfile`'s
 * answer.  They are envelope keys, not row fields, so they live apart
 * from {@link PROFILE_WIRE_FIELDS} -- the gate compares the row fields
 * with the daemon's row, and the envelope keys with the daemon's
 * answers.
 */
export const PROFILE_ENVELOPE_KEYS = {
  profiles: "profiles",
  profileOverride: "profileOverride",
  profile: "profile",
} as const;

/**
 * The wire value that means "no override -- let the intent classifier
 * decide".
 *
 * <p>This is the daemon's own word: `AetherCodeMethods.setProfile`
 * treats `"auto"`, a blank value and a missing value alike, and answers
 * with a null profile.  The desktop sends the same word
 * (`rpc.setProfile(null)` sends `profile: 'auto'`).
 */
export const AUTO_PROFILE = "auto";

/** One profile, as the daemon publishes it. */
export interface ProfileRow {
  /** The stable name -- this is what the override carries on the wire. */
  name: string;
  /** The human label (the daemon's own copy). */
  label: string;
  /** The one-line description (the daemon's own copy). */
  description: string;
}

/**
 * The "no override" row, in the shape of a profile row.
 *
 * <p>It is FIRST in the picker: handing the decision back to the
 * classifier is the default posture, so it belongs at the top of the
 * list rather than at the bottom where it has to be hunted for.
 */
export const AUTO_PROFILE_ROW: ProfileRow = {
  name: AUTO_PROFILE,
  label: "Auto — let the intent classifier decide",
  description: "each turn is classified on its own; no override is in force",
};

function str(o: unknown, key: string): string {
  if (!o || typeof o !== "object") return "";
  const v = (o as Record<string, unknown>)[key];
  return typeof v === "string" ? v : "";
}

/**
 * Read the profile rows out of a `getState` (or `setProfile`) answer.
 *
 * <p>An answer with no catalogue yields an empty list -- never a crash,
 * and never the answer object itself mistaken for a row.
 *
 * <p>A row with no name is DROPPED: a row the client cannot name is a
 * row the client cannot send back to the daemon.
 */
export function readProfileRows(raw: unknown): ProfileRow[] {
  if (!raw || typeof raw !== "object") return [];
  const list = (raw as Record<string, unknown>)[PROFILE_ENVELOPE_KEYS.profiles];
  if (!Array.isArray(list)) return [];
  const out: ProfileRow[] = [];
  for (const row of list) {
    const name = str(row, PROFILE_WIRE_FIELDS.name);
    if (!name) continue;
    out.push({
      name,
      label: str(row, PROFILE_WIRE_FIELDS.label),
      description: str(row, PROFILE_WIRE_FIELDS.description),
    });
  }
  return out;
}

/**
 * The rows a picker shows: the "auto" row first, then the daemon's own.
 *
 * <p>Both renderers call THIS function, so the "auto" row is written
 * once and cannot be worded two ways.
 */
export function readProfilePickerRows(raw: unknown): ProfileRow[] {
  return [AUTO_PROFILE_ROW, ...readProfileRows(raw)];
}

/**
 * The override in force, or null when there is none.
 *
 * ★ R486: THE KEY'S PRESENCE IS THE DISCRIMINATOR ★
 *
 * <p>The daemon publishes the pin under TWO names, because it answers two
 * different RPCs — and `profile` means something ELSE in one of them:
 *
 * <ul>
 *   <li>`getState` publishes `profile` = the RESOLVED profile (the one the
 *       classifier chose, or the pin when there is one) and
 *       `profileOverride` = the pin (null for "auto");</li>
 *   <li>`setProfile`'s answer publishes `profile` = the PIN and no
 *       `profileOverride` at all;</li>
 * </ul>
 *
 * <p>So "read `profile` when `profileOverride` is missing or null" — which
 * is what this reader used to do — turns "the classifier chose `builder`"
 * into "you pinned `builder`". The TUI would then show a lock on a profile
 * nobody pinned, and the picker's "(current)" badge would light up on the
 * wrong row.
 *
 * <p>⇒ the rule is: if the answer carries the `profileOverride` key, THAT
 * is the answer (null included — "the key is there and it is null" means
 * "auto"); only an answer WITHOUT the key is a `setProfile` answer, and
 * there `profile` is the pin.
 */
export function readProfileOverride(raw: unknown): string | null {
  if (!raw || typeof raw !== "object") return null;
  const obj = raw as Record<string, unknown>;
  const key = PROFILE_ENVELOPE_KEYS.profileOverride;
  if (Object.prototype.hasOwnProperty.call(obj, key)) {
    const v = obj[key];
    return typeof v === "string" && v.length > 0 ? v : null;
  }
  const v = obj[PROFILE_ENVELOPE_KEYS.profile];
  return typeof v === "string" && v.length > 0 ? v : null;
}
