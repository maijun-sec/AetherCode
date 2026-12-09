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
 * R486: the reader for the daemon's VERDICT.
 *
 * ## The gap this module was born from
 *
 * The daemon decides, for every turn, what the turn IS ABOUT and what the
 * agent MAY do — and it publishes that decision:
 *
 *   - on the `run_start` frame (`intent` / `intentLabel` / `intentReason` /
 *     `intentRecognized` / `profile` / `profileLabel` / `profileOverride`);
 *   - in `getState` (the same seven names).
 *
 * The desktop showed it. The TUI showed NOTHING: `intentLabel`,
 * `intentReason` and `profileLabel` had zero occurrences in the whole TUI
 * source tree. So a mis-classified turn was invisible in the terminal —
 * the user saw "it did the wrong thing" and never saw "it thought this
 * turn was about X, and here is why".
 *
 * ⇒ A verdict one renderer shows and the other does not is not a feature of
 * the product; it is a feature of that renderer. §7.2 row 135 of the gap
 * register is exactly this, and it sat open while the daemon grew the
 * verdict from one field to six.
 *
 * ## The rules
 *
 * ★ THE VERDICT IS THE DAEMON'S ★ this module READS the daemon's answer;
 * it never classifies, never guesses a label, and never decides what the
 * profile should have been. The label it shows is the daemon's own string
 * (the daemon's labels are Chinese — the TUI shows them as they are; the
 * connective words are the TUI's own English UI copy).
 *
 * ★ ONE READER, TWO ANSWERS ★ `getState` and the `run_start` frame carry
 * the SAME seven names for the SAME seven things, so ONE parser reads both.
 * That is why the daemon publishes `profileOverride` on the frame too
 * (R486): without it the two answers had different shapes, and a client
 * would need a reader per answer — two readers, two chances to drift.
 *
 * ★ A NON-VERDICT ANSWER IS NOT A VERDICT ★ `setProfile`'s answer carries
 * a `profile` key too, and there it means "the pin you just set", not
 * "the profile the classifier resolved". Reading it as a verdict would
 * show a profile that never governed anything. ⇒ the reader only accepts
 * an answer that actually carries verdict keys.
 */

/**
 * The wire field names of the verdict, in ONE place.
 *
 * <p>These are the daemon's names (`AetherCodeMethods.getState` and
 * `AetherCodeMethods.eventToMap`), kept verbatim — a client that renamed
 * them would be a second vocabulary.
 */
export const VERDICT_WIRE_FIELDS = {
  intent: "intent",
  intentLabel: "intentLabel",
  intentReason: "intentReason",
  intentRecognized: "intentRecognized",
  profile: "profile",
  profileLabel: "profileLabel",
  profileOverride: "profileOverride",
} as const;

/** The daemon's verdict for one turn. */
export interface VerdictRow {
  /** The intent's token (`code_change`, `research`, …). */
  intent: string | null;
  /** The intent's human label — the daemon's own copy. */
  intentLabel: string | null;
  /** WHY the classifier decided that — the daemon's own copy. */
  intentReason: string | null;
  /**
   * ★ R491: DID EITHER AXIS RECOGNISE SOMETHING? ★ the daemon's own
   * answer — the label alone cannot say it (the label is the DOMAIN
   * axis's kind, and the domain axis may say UNCERTAIN while the
   * capability axis matched).
   *
   * <p>`null` means "there is no verdict at all", which is a different
   * answer from `false` ("there is a verdict, and it recognised
   * nothing").
   */
  intentRecognized: boolean | null;
  /** The RESOLVED profile's name (the override when set, else the classifier's). */
  profile: string | null;
  /** The RESOLVED profile's label — the daemon's own copy. */
  profileLabel: string | null;
  /** The user's PIN, or null when the classifier decides. */
  profileOverride: string | null;
}

/**
 * "No verdict" — the honest answer before the first turn of a session.
 *
 * <p>Not an empty object with missing keys: every field is explicitly
 * null, so a reader never has to ask "is this key there?".
 */
export const EMPTY_VERDICT: VerdictRow = {
  intent: null,
  intentLabel: null,
  intentReason: null,
  intentRecognized: null,
  profile: null,
  profileLabel: null,
  profileOverride: null,
};

function isObject(v: unknown): v is Record<string, unknown> {
  return !!v && typeof v === "object";
}

function hasOwn(obj: Record<string, unknown>, key: string): boolean {
  return Object.prototype.hasOwnProperty.call(obj, key);
}

/** A non-empty string under `key`, or null. */
function str(obj: Record<string, unknown>, key: string): string | null {
  const v = obj[key];
  return typeof v === "string" && v.length > 0 ? v : null;
}

/**
 * A BOOLEAN under `key`, or null.
 *
 * <p>★ THREE STATES, NOT TWO ★ `null` means "the daemon did not say"
 * (an older daemon, or an answer with no verdict) and `false` means "the
 * daemon said no" ⇒ ⇒ a reader must not turn an absent bit into a
 * "no".
 */
function bool(obj: Record<string, unknown>, key: string): boolean | null {
  const v = obj[key];
  return typeof v === "boolean" ? v : null;
}

/**
 * Is this answer a VERDICT-shaped answer?
 *
 * <p>The discriminator is the PRESENCE of a verdict key — not its value:
 * the daemon publishes `intent: null` when a run started outside the main
 * loop, and that is still a verdict-shaped answer ("no verdict").
 *
 * <p>`setProfile`'s answer carries none of these keys, and there its
 * `profile` means the PIN — so accepting it as a verdict would show a
 * profile that never governed anything.
 */
export function isVerdictAnswer(raw: unknown): boolean {
  if (!isObject(raw)) return false;
  return (
    hasOwn(raw, VERDICT_WIRE_FIELDS.intent) ||
    hasOwn(raw, VERDICT_WIRE_FIELDS.intentLabel) ||
    hasOwn(raw, VERDICT_WIRE_FIELDS.intentReason)
  );
}

/**
 * Read the verdict out of a `getState` answer or a `run_start` frame.
 *
 * <p>An answer that is not verdict-shaped yields {@link EMPTY_VERDICT} —
 * never a crash, and never the answer object mistaken for a verdict.
 */
export function readVerdict(raw: unknown): VerdictRow {
  if (!isVerdictAnswer(raw)) return EMPTY_VERDICT;
  const obj = raw as Record<string, unknown>;
  return {
    intent: str(obj, VERDICT_WIRE_FIELDS.intent),
    intentLabel: str(obj, VERDICT_WIRE_FIELDS.intentLabel),
    intentReason: str(obj, VERDICT_WIRE_FIELDS.intentReason),
    intentRecognized: bool(obj, VERDICT_WIRE_FIELDS.intentRecognized),
    profile: str(obj, VERDICT_WIRE_FIELDS.profile),
    profileLabel: str(obj, VERDICT_WIRE_FIELDS.profileLabel),
    profileOverride: str(obj, VERDICT_WIRE_FIELDS.profileOverride),
  };
}

/** Is there anything to show? */
export function hasVerdict(v: VerdictRow | null | undefined): boolean {
  if (!v) return false;
  return !!(v.intentLabel || v.intent || v.profileLabel || v.profile);
}

/**
 * The parts of the verdict chip, in the order they are shown.
 *
 * <p>Each part is a SEPARATE string so a renderer can drop the tail
 * (the reason is the first thing to go when the terminal is narrow)
 * instead of showing half a word.
 */
export interface VerdictChipParts {
  /** "intent: <the daemon's label>" */
  intent: string;
  /** "profile: <the daemon's label>" */
  profile: string;
  /** the pin marker, or "" when nothing is pinned */
  lock: string;
  /** "reason: <the daemon's reason>", or "" when there is none */
  reason: string;
}

/** The marker that says "this profile was PINNED, not chosen". */
export const PROFILE_PIN_MARK = "\u{1F512}";

/**
 * The chip's parts, from the daemon's verdict.
 *
 * <p>The words are the TUI's own UI copy; the VALUES are the daemon's.
 * A missing label falls back to the name (`profile`), and a missing
 * everything yields empty parts — the renderer then shows nothing rather
 * than a half-empty chip.
 */
export function verdictChipParts(v: VerdictRow): VerdictChipParts {
  const intentLabel = v.intentLabel ?? v.intent ?? "";
  const profileLabel = v.profileLabel ?? v.profile ?? "";
  return {
    intent: intentLabel ? `intent: ${intentLabel}` : "",
    profile: profileLabel ? `profile: ${profileLabel}` : "",
    lock: v.profileOverride ? PROFILE_PIN_MARK : "",
    reason: v.intentReason ? `reason: ${v.intentReason}` : "",
  };
}

/**
 * The chip as ONE string.
 *
 * <p>The parts are joined with " · " — the same separator the header and
 * the line renderer already use for their status rows.
 */
export function verdictChipText(v: VerdictRow, withReason: boolean): string {
  const parts = verdictChipParts(v);
  const chunks: string[] = [];
  if (parts.intent) chunks.push(parts.intent);
  if (parts.profile) chunks.push(`${parts.profile} ${parts.lock}`.trim());
  if (withReason && parts.reason) chunks.push(parts.reason);
  return chunks.join(" · ");
}

/**
 * ★ R491: THE TURN'S OWN LINE — WHAT IT WAS ABOUT, AND WHY ★
 *
 * <p>★ WHY THE REASON TRAVELS WITH THE TURN ★ the header's chip lives on
 * the caption row, and a narrow terminal drops the chip's TAIL first —
 * which used to be the reason, the one part the user needs when the
 * verdict looks wrong.  ⇒ ⇒ the reason moves into the scrolling area,
 * where it belongs to the turn it explains and where the width is not
 * a constraint.
 *
 * <p>★ AND THE VERDICT-LEVEL ANSWER COMES ALONG ★ "did either axis
 * recognise something?" is a question the label cannot answer, so the
 * daemon's own bit is shown here beside the reason that explains it.
 *
 * <p>★ ONE SOURCE ★ the parts come from {@link verdictChipParts} — the
 * same helper the chip uses — so the line and the chip cannot word the
 * same verdict differently.
 *
 * @returns the line, or null when the verdict says nothing worth a line.
 */
export function verdictTurnLine(v: VerdictRow): string | null {
  const parts = verdictChipParts(v);
  const chunks: string[] = [];
  if (parts.intent) chunks.push(parts.intent);
  if (v.intentRecognized !== null) {
    chunks.push(`recognized: ${v.intentRecognized ? "yes" : "no"}`);
  }
  if (parts.reason) chunks.push(parts.reason);
  return chunks.length ? chunks.join(" · ") : null;
}
