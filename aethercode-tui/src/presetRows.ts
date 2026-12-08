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
 * R459: the reader for the daemon's PERMISSION PRESET catalogue.
 *
 * ## The defect this module was born from
 *
 * `components/permissions/PresetSelector.tsx` carried a HAND-WRITTEN catalogue
 * (`PRESETS`): three presets whose `toolCategories` named `fs.read`,
 * `fs.glob`, `search.*`, `shell.command.*` and `fs.write` -- NOT ONE of which
 * is a tool name the product has (they are `file_read`, `glob`, `grep`,
 * `bash`, `file_write`, `file_edit`, `notebook_edit`).  The desktop kept a
 * second copy, and a THIRD copy of the CURRENT preset in `localStorage`.
 *
 * ⇒ three copies of one list, none of which could be right, and the badge
 * that was supposed to light up never did: the daemon published no
 * `activePreset` at all, so the client had nothing to read.
 *
 * ## The rule
 *
 * ★ THE CATALOGUE IS THE DAEMON'S ★
 *
 * The daemon owns the catalogue (`PermissionPresets` in aethercode-permission)
 * and publishes it over `grants/list`, beside the preset it currently has on
 * record.  This module READS that answer; it does not translate it into a
 * client-shaped record, because a translation is a second vocabulary -- and a
 * second vocabulary is where the two sides drift.  The rows keep the daemon's
 * field names (`id`, `summary`, `rules`, `tool`, `decision`).
 *
 * The id is an OPAQUE STRING here: the client has no catalogue left to check
 * it against.  The daemon is the one that validates a preset name
 * (`grants/setPreset` answers `unknown preset: ...` for a name it does not
 * know) -- a second validator on the client side could only be a copy of the
 * one that matters.
 *
 * ## The one thing this module does NOT do
 *
 * It does not fall back to a guess.  An answer with no catalogue yields an
 * EMPTY list and NO active preset -- "this daemon publishes no presets" is a
 * fact the caller can show; a plausible-looking default would be a lie.
 *
 * `scripts/test/r459-grants-preset.test.mjs` holds this module against the
 * daemon's SOURCE, in both directions.
 */

/**
 * The wire field names of a preset, in ONE place.
 *
 * <p>The daemon's catalogue row (`GrantMethods.from`) is
 * `{ id, summary, rules: [{ tool, decision }] }`, and its `grants/list`
 * envelope carries the rows under `presets` beside `activePreset`.
 */
export const PRESET_WIRE_FIELDS = {
  activePreset: "activePreset",
  presets: "presets",
  id: "id",
  summary: "summary",
  rules: "rules",
  tool: "tool",
  decision: "decision",
} as const;

/** One rule of a preset: a tool name and what to do with it. */
export interface PresetRule {
  /** The product's own tool name (`file_read`, `bash`, ...). */
  tool: string;
  /** `allow` or `deny`. */
  decision: "allow" | "deny";
}

/** One preset, as the daemon publishes it. */
export interface PresetRow {
  id: string;
  summary: string;
  rules: PresetRule[];
}

function str(o: unknown, key: string): string {
  if (!o || typeof o !== "object") return "";
  const v = (o as Record<string, unknown>)[key];
  return typeof v === "string" ? v : "";
}

/**
 * Read one rule row.
 *
 * <p>A rule whose decision is neither `allow` nor `deny` is DROPPED rather
 * than guessed into one of them: a rule the client cannot interpret is not a
 * rule the client may show as if it knew what it says.
 */
function readRule(raw: unknown): PresetRule | null {
  const tool = str(raw, PRESET_WIRE_FIELDS.tool);
  const decision = str(raw, PRESET_WIRE_FIELDS.decision);
  if (!tool) return null;
  if (decision !== "allow" && decision !== "deny") return null;
  return { tool, decision };
}

/**
 * Read the preset rows out of a `grants/list` answer.
 *
 * <p>An answer with no catalogue yields an empty list -- never a crash, and
 * never the answer object itself mistaken for a row.
 */
export function readPresetRows(raw: unknown): PresetRow[] {
  if (!raw || typeof raw !== "object") return [];
  const list = (raw as Record<string, unknown>)[PRESET_WIRE_FIELDS.presets];
  if (!Array.isArray(list)) return [];
  const out: PresetRow[] = [];
  for (const row of list) {
    const id = str(row, PRESET_WIRE_FIELDS.id);
    if (!id) continue;
    const rawRules = (row as Record<string, unknown>)[PRESET_WIRE_FIELDS.rules];
    const rules: PresetRule[] = [];
    if (Array.isArray(rawRules)) {
      for (const r of rawRules) {
        const rule = readRule(r);
        if (rule) rules.push(rule);
      }
    }
    out.push({ id, summary: str(row, PRESET_WIRE_FIELDS.summary), rules });
  }
  return out;
}

/**
 * The preset the daemon says is on record.
 *
 * <p>`null` when the daemon has none -- NOT a guess at a default.  The
 * "(current)" badge lights up on the daemon's word or not at all.
 */
export function readActivePreset(raw: unknown): string | null {
  if (!raw || typeof raw !== "object") return null;
  const v = (raw as Record<string, unknown>)[PRESET_WIRE_FIELDS.activePreset];
  if (typeof v === "string" && v.length > 0) return v;
  return null;
}

/**
 * The rule rows of a preset, as one line each: `file_read allow`.
 *
 * <p>The card shows the tool names the DAEMON published -- the whole point of
 * publishing them.  A card that listed the client's own idea of the tools
 * would be the copy this module exists to delete.
 */
export function presetRuleLines(row: PresetRow): string[] {
  return row.rules.map((r) => `${r.tool} ${r.decision}`);
}
