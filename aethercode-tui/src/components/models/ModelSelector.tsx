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
 * R458: the model picker -- the Ink half of `/model`.
 *
 * ## What this component used to be
 *
 * It carried a HAND-WRITTEN catalog (`MODELS`): six models, with their
 * context windows, their prices and their capability badges, all typed in
 * by hand.  The daemon publishes the real catalog over `model/list`
 * (`AetherCodeMethods.listAvailableModels`), so the hand-written one was
 * a SECOND COPY of a list the daemon already owns -- and a copy that
 * could not be right: the daemon's rows carry `context`, `inputPer1k`
 * and `outputPer1k`, while the hand-written rows carried
 * `contextWindow`, `priceIn` and `priceOut`.
 *
 * The component was also unreachable: no user could open it (it sat on
 * the R450 exemption list).  A picker nobody can open is a picker whose
 * catalog nobody has ever compared with the daemon's.
 *
 * ## What it is now
 *
 * The rows are the DAEMON'S rows, in the daemon's words -- read by
 * `src/modelRows.ts`, which is the ONE place that knows the field names.
 * ★ THE CLIENT'S VOCABULARY IS THE DAEMON'S VOCABULARY ★  there is no
 * `ModelProfile` here any more: a second shape is a second vocabulary,
 * and that is where the two sides drift.
 *
 * The only arithmetic is the UNIT CONVERSION (dollars per 1K -> per
 * million), and it lives in the leaf module so a second caller cannot
 * invent its own factor.
 *
 * The capability badges are gone because the daemon does not publish
 * capabilities.  What it DOES publish is shown instead: whether the row
 * is the provider's default, whether it has an API key, and where it
 * compacts.
 *
 * The key hint is rendered from `src/componentKeys.ts` (R379/R381), so
 * the keys this panel advertises are the keys it actually binds.
 */

import React, { useEffect, useMemo, useState } from "react";
import { Box, Text, useInput } from "ink";
import { t } from "../../theme.js";
// R388j — the shell draws the frame; the body draws the content.
import { PanelBody, fitRow, blank } from "../PanelBody.js";
// R379/R381 — the key hint comes from the ONE registry.
import { hintFor } from "../../componentKeys.js";
// R458 — the daemon's rows, in the daemon's words.
import { pricePerMillion, type ModelRow } from "../../modelRows.js";

export interface ModelSelectorProps {
  /**
   * The model catalog -- the daemon's rows, as read by
   * `src/modelRows.ts`.  There is no default: a picker with no catalog
   * has nothing to pick, and a built-in one would be a second truth.
   */
  models: ModelRow[];
  /** The model currently in force (the daemon's `currentModel`). */
  current?: string | null;
  /** Fired when the user picks a model (Enter). */
  onSelect?: (model: ModelRow) => void;
  /** Fired when the user presses Esc. */
  onCancel?: () => void;
  /**
   * R388j: the CONTENT width -- the cells available between the shell's
   * border columns.  Every row is laid out to this number.
   */
  width?: number;
  /** Cap visible rows. */
  maxVisible?: number;
}

// --------------------------------------------------------------------
//  Pure helpers
// --------------------------------------------------------------------

/** Group a list of models by provider (sorted). */
export function groupModelsByProvider(
  models: ModelRow[],
): Array<{ provider: string; items: ModelRow[] }> {
  const map = new Map<string, ModelRow[]>();
  for (const m of models) {
    const arr = map.get(m.provider) ?? [];
    arr.push(m);
    map.set(m.provider, arr);
  }
  const out: Array<{ provider: string; items: ModelRow[] }> = [];
  for (const [provider, items] of map) {
    items.sort((a, b) => a.name.localeCompare(b.name));
    out.push({ provider, items });
  }
  out.sort((a, b) => a.provider.localeCompare(b.provider));
  return out;
}

/** Render a $/M value. 0 -> "-". < 1 -> "$0.50" style. */
export function formatPrice(usd: number): string {
  if (!Number.isFinite(usd) || usd <= 0) return "-";
  if (usd < 1) return `$${usd.toFixed(2)}`;
  if (usd < 10) return `$${usd.toFixed(1)}`;
  return `$${usd.toFixed(0)}`;
}

/** Render a context-window value. 200_000 -> "200k". */
export function formatContext(tokens: number): string {
  if (!Number.isFinite(tokens) || tokens <= 0) return "-";
  if (tokens < 1000) return String(tokens);
  if (tokens < 1_000_000) {
    const k = tokens / 1000;
    return k % 1 === 0 ? `${k}k` : `${k.toFixed(0)}k`;
  }
  return `${(tokens / 1_000_000).toFixed(1)}M`;
}

/** Render a maxOutput value. */
export function formatMaxOutput(tokens: number): string {
  if (!Number.isFinite(tokens) || tokens <= 0) return "-";
  if (tokens < 1000) return String(tokens);
  if (tokens < 1_000_000) {
    const k = tokens / 1000;
    return k % 1 === 0 ? `${k}k` : `${k.toFixed(0)}k`;
  }
  return `${(tokens / 1_000_000).toFixed(1)}M`;
}

/**
 * The badges a row can carry -- all of them things the DAEMON says.
 *
 * <p>R458: the old badges (`vision`, `tools`, `json`, `reasoning`) came
 * from the hand-written catalog; the daemon publishes no capabilities
 * at all, so showing them would have been showing the client's own
 * invention.
 */
export function badgesFor(model: ModelRow): string[] {
  const out: string[] = [];
  if (model.default) out.push("default");
  if (!model.hasApiKey) out.push("no key");
  if (model.compact && model.compact.compactAt > 0) {
    out.push(`compact@${formatContext(model.compact.compactAt)}`);
  }
  return out;
}

// --------------------------------------------------------------------
//  Component
// --------------------------------------------------------------------

const PROVIDER_COLOR: Record<string, string> = {
  anthropic: "yellowBright",
  openai: "green",
  google: "blue",
};

export const ModelSelector: React.FC<ModelSelectorProps> = ({
  models,
  current = null,
  onSelect,
  onCancel,
  width = 76,
  maxVisible = 12,
}) => {
  const [highlight, setHighlight] = useState(0);

  const grouped = useMemo(() => groupModelsByProvider(models), [models]);

  // Flatten the grouped list for highlight navigation.
  const flat: ModelRow[] = useMemo(() => {
    const out: ModelRow[] = [];
    for (const g of grouped) for (const m of g.items) out.push(m);
    return out;
  }, [grouped]);

  // Clamp the highlight when the catalog changes.
  useEffect(() => {
    if (highlight >= flat.length) {
      setHighlight(Math.max(0, flat.length - 1));
    }
  }, [flat.length, highlight]);

  useInput((input, key) => {
    if (key.escape) {
      if (onCancel) onCancel();
      return;
    }
    if (key.return) {
      const m = flat[highlight];
      if (m && onSelect) onSelect(m);
      return;
    }
    if (key.upArrow || input === "k") {
      setHighlight((h) => (h - 1 + flat.length) % Math.max(1, flat.length));
      return;
    }
    if (key.downArrow || input === "j") {
      setHighlight((h) => (h + 1) % Math.max(1, flat.length));
      return;
    }
  });

  const scroll = Math.max(
    0,
    Math.min(highlight - Math.floor(maxVisible / 2), Math.max(0, flat.length - maxVisible)),
  );
  const visible = flat.slice(scroll, scroll + maxVisible);
  const hint = hintFor("components/models/ModelSelector.tsx");

  if (flat.length === 0) {
    return (
      <PanelBody width={width} title="Model">
        <Text>{blank(width)}</Text>
        <Text dimColor>{fitRow("the daemon listed no models", width)}</Text>
        <Text>{blank(width)}</Text>
        <Text dimColor>{fitRow(hint, width)}</Text>
      </PanelBody>
    );
  }

  return (
    <PanelBody width={width} title="Model">
      <Text>{blank(width)}</Text>
      {visible.map((m) => {
        const idx = flat.indexOf(m);
        const isHi = idx === highlight;
        const isCurrent = m.name === current;
        const badges = badgesFor(m);
        const name = `${m.name} (${m.provider})`;
        const tail = badges.length ? ` [${badges.join(" ")}]` : "";
        const marker = isCurrent ? " [current]" : "";
        const row = `${isHi ? ">" : " "} ${name}${tail}${marker}`;
        return (
          <Text key={m.id || m.name} color={isHi ? "cyan" : undefined} bold={isHi}>
            {fitRow(row, width)}
          </Text>
        );
      })}
      <Text>{blank(width)}</Text>
      {(() => {
        const m = flat[highlight];
        if (!m) return null;
        const detail =
          `ctx ${formatContext(m.context)} | out ${formatMaxOutput(m.maxOutput)}` +
          ` | $/M in ${formatPrice(pricePerMillion(m.inputPer1k))}` +
          ` out ${formatPrice(pricePerMillion(m.outputPer1k))}` +
          (m.apiKeyEnv ? ` | key ${m.apiKeyEnv}` : "");
        return (
          <>
            <Text dimColor>{fitRow(detail, width)}</Text>
            <Text>{blank(width)}</Text>
          </>
        );
      })()}
      <Text dimColor>{fitRow(hint, width)}</Text>
    </PanelBody>
  );
};

export default ModelSelector;
