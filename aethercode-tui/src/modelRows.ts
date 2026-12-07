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
 * R458: the reader for the daemon's MODEL rows.
 *
 * ## The defect this module was born from
 *
 * `components/models/ModelSelector.tsx` carried a HAND-WRITTEN catalog
 * (`MODELS`): six models with their context windows, their prices and
 * their capability badges, all typed in by hand.  The daemon publishes
 * the real catalog over `model/list` (`AetherCodeMethods.listAvailableModels`),
 * so the hand-written one was a SECOND COPY of a list the daemon already
 * owns -- and it was a copy that could not be right: the daemon's rows
 * carry `context`, `inputPer1k` and `outputPer1k`, while the hand-written
 * rows carried `contextWindow`, `priceIn` and `priceOut`.
 *
 * ## The rule
 *
 * ★ THE CLIENT'S VOCABULARY IS THE DAEMON'S VOCABULARY ★
 *
 * This module does NOT translate the row into a client-shaped record.
 * The row keeps the daemon's field names (`context`, `inputPer1k`,
 * `outputPer1k`, `default`, ...), because a translation is a second
 * vocabulary -- and a second vocabulary is where the two sides drift.
 * The ONLY arithmetic here is the UNIT CONVERSION, which is a fact about
 * the wire, not a renaming: the daemon publishes dollars per 1K tokens
 * and the picker shows dollars per million.
 *
 * The fields the daemon publishes that the picker does NOT show are
 * NAMED in `MODEL_FIELDS_NOT_SHOWN` -- a dropped field has to be named,
 * otherwise "we show the model" and "we show everything the daemon says
 * about the model" are the same sentence.
 *
 * `scripts/test/r458-model-picker.test.mjs` holds this module against the
 * daemon's SOURCE, in both directions.
 */

import { ENVELOPE_KEYS, envelopeRows } from "./rpcEnvelope.js";

/**
 * The wire field names of a model row, in ONE place.
 *
 * <p>The daemon's model row (`AetherCodeMethods.listAvailableModels`) is
 * `{ id, name, provider, apiKeyEnv, hasApiKey, inputPer1k, outputPer1k,
 * context, maxOutput, default, compact }`.
 */
export const MODEL_WIRE_FIELDS = {
  id: "id",
  name: "name",
  provider: "provider",
  apiKeyEnv: "apiKeyEnv",
  hasApiKey: "hasApiKey",
  inputPer1k: "inputPer1k",
  outputPer1k: "outputPer1k",
  context: "context",
  maxOutput: "maxOutput",
  isDefault: "default",
  compact: "compact",
} as const;

/**
 * The model fields the daemon publishes that the picker does NOT show.
 *
 * <p>`id` is not shown because the daemon sets `name` to the very same
 * value (`mm.put("name", m.id())`) -- showing both would print the id
 * twice.
 */
export const MODEL_FIELDS_NOT_SHOWN: readonly string[] = ["id"];

/** The compact configuration the daemon publishes per model. */
export interface ModelCompact {
  contextWindow: number;
  compactAt: number;
  preserveTail: number;
  strategy: string;
}

/** One row of the daemon's model list, in the daemon's own words. */
export interface ModelRow {
  id: string;
  name: string;
  provider: string;
  apiKeyEnv: string;
  hasApiKey: boolean;
  /** Dollars per 1K input tokens -- the daemon's unit. */
  inputPer1k: number;
  /** Dollars per 1K output tokens -- the daemon's unit. */
  outputPer1k: number;
  /** The context window, in tokens. */
  context: number;
  /** The output ceiling, in tokens. */
  maxOutput: number;
  /** Whether this is the provider's default model. */
  default: boolean;
  compact?: ModelCompact;
}

function str(o: unknown, key: string): string {
  if (!o || typeof o !== "object") return "";
  const v = (o as Record<string, unknown>)[key];
  return typeof v === "string" ? v : "";
}

function num(o: unknown, key: string): number {
  if (!o || typeof o !== "object") return 0;
  const v = (o as Record<string, unknown>)[key];
  return typeof v === "number" && Number.isFinite(v) ? v : 0;
}

function bool(o: unknown, key: string): boolean {
  if (!o || typeof o !== "object") return false;
  return (o as Record<string, unknown>)[key] === true;
}

function compactOf(o: unknown): ModelCompact | undefined {
  if (!o || typeof o !== "object") return undefined;
  const c = (o as Record<string, unknown>)[MODEL_WIRE_FIELDS.compact];
  if (!c || typeof c !== "object") return undefined;
  return {
    contextWindow: num(c, "contextWindow"),
    compactAt: num(c, "compactAt"),
    preserveTail: num(c, "preserveTail"),
    strategy: str(c, "strategy"),
  };
}

/**
 * Read the model rows out of a `model/list` answer.
 *
 * <p>An answer with no rows yields an empty list -- never a crash, and
 * never the answer object itself mistaken for a row.
 */
export function readModelRows(raw: unknown): ModelRow[] {
  return envelopeRows(raw, ENVELOPE_KEYS.listAvailableModels).map((r) => ({
    id: str(r, MODEL_WIRE_FIELDS.id),
    name: str(r, MODEL_WIRE_FIELDS.name),
    provider: str(r, MODEL_WIRE_FIELDS.provider),
    apiKeyEnv: str(r, MODEL_WIRE_FIELDS.apiKeyEnv),
    hasApiKey: bool(r, MODEL_WIRE_FIELDS.hasApiKey),
    inputPer1k: num(r, MODEL_WIRE_FIELDS.inputPer1k),
    outputPer1k: num(r, MODEL_WIRE_FIELDS.outputPer1k),
    context: num(r, MODEL_WIRE_FIELDS.context),
    maxOutput: num(r, MODEL_WIRE_FIELDS.maxOutput),
    default: bool(r, MODEL_WIRE_FIELDS.isDefault),
    compact: compactOf(r),
  }));
}

/**
 * The model the daemon says is in force.
 *
 * <p>The daemon publishes `currentModel` beside the rows; when it is
 * absent the row marked `default` is the best answer available.
 */
export function currentModelName(raw: unknown): string | null {
  if (!raw || typeof raw !== "object") return null;
  const v = (raw as Record<string, unknown>).currentModel;
  if (typeof v === "string" && v.length > 0) return v;
  const rows = readModelRows(raw);
  const fallback = rows.find((m) => m.default);
  return fallback ? fallback.name : null;
}

/**
 * Dollars per MILLION tokens, from the daemon's dollars per 1K.
 *
 * <p>This is a UNIT CONVERSION, not a renaming: the wire carries
 * `inputPer1k` / `outputPer1k` and the picker prints "$/M".  The factor
 * lives here so the gate can pin it (and so a second caller cannot
 * invent its own).
 */
export function pricePerMillion(per1k: number): number {
  if (!Number.isFinite(per1k) || per1k <= 0) return 0;
  return per1k * 1000;
}
