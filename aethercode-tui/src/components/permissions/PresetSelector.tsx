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
 * T-6-11 / spec.md §9 / design.md §5.1: the TUI's
 * {@code PresetSelector}.
 *
 * <p>R459: the cards are the DAEMON'S cards.  This component used to carry
 * a hand-written catalogue of three presets (`permissive` / `cautious` /
 * `strict`) whose `toolCategories` named {@code fs.read}, {@code fs.glob},
 * {@code search.*}, {@code shell.command.*} and {@code fs.write} -- not one
 * of which is a tool name the product has.  The daemon publishes the real
 * catalogue over {@code grants/list} (`PermissionPresets`), so the rows now
 * ARRIVE from the host and this component renders what it is given.
 *
 * <p>Each card shows: the preset id, the daemon's own summary, the tool
 * rules the daemon published, and an "Apply" affordance (or a "(current)"
 * badge when the daemon says this preset is the one on record).
 * Picking a card fires {@code onApply(presetId)}.
 *
 * <p>★ THE ID IS AN OPAQUE STRING ★  the client has no catalogue left to
 * check a preset name against -- the daemon is the one that validates it
 * ({@code grants/setPreset} answers {@code unknown preset: …} for a name it
 * does not know).  A client-side union of preset ids would be a second
 * catalogue, and a preset the daemon adds could never be picked.
 *
 * <p>★ NO DIGIT QUICK-SELECT ★  the old component bound {@code 1}, {@code 2}
 * and {@code 3} to "pick the n-th preset" -- which is a claim about HOW MANY
 * presets the daemon has, made by the client.  Worse: this component is
 * rendered INSIDE {@code GrantsManager}, whose own handler binds {@code 1}
 * to {@code 4} for the SCOPE FILTER -- two live handlers on the same key,
 * so pressing a scope-filter key also APPLIED a permission preset.  A
 * filter key must not change the permission posture.  The digits are gone;
 * the cards are navigated with ←/→ and applied with Enter, exactly like the
 * model picker (R458), whose catalogue the daemon owns too.
 *
 * <p>R454: two helpers that used to be listed here are gone.
 * `formatPresetLine` (a joined "name -- summary" line) and
 * `isValidPreset` (a validator for the `grants/setPreset`
 * parameter) had no caller at all.  Neither promise was kept:
 * the compact column is 32 cells wide and the compact layout
 * already prints the summary UNDER the name, and the DAEMON
 * validates the preset name itself (`GrantHandlers.setPreset`
 * throws on an unknown preset) -- a second validator on the
 * client side can only be a copy of the one that matters.
 */

import React from "react";
import { Box, Text, useInput } from "ink";
import { hintFor, proseFor } from "../../componentKeys.js";
import { t } from "../../theme.js";
import type { PresetRow } from "../../presetRows.js";

// --------------------------------------------------------------------
//  Component
// --------------------------------------------------------------------

export interface PresetSelectorProps {
  /** The catalogue the DAEMON published over `grants/list`. */
  presets: PresetRow[];
  /** The preset the daemon says is on record, if any. Drives the
   *  "(current)" badge. */
  active?: string | null;
  /** Fired when the user picks a preset and presses
   *  Enter / clicks Apply. */
  onApply?: (presetId: string) => void;
  /** When true, render in a compact single-column form
   *  (used by {@link GrantsManager}). Default: false
   *  (cards side-by-side). */
  compact?: boolean;
  /** Initial highlighted card. Default: 0. */
  initialIndex?: number;
}

/**
 * The card colours, by POSITION.
 *
 * <p>Not by id: a colour table keyed by preset id would be a second copy of
 * the catalogue -- it would have to be extended every time the daemon adds a
 * preset, and it would colour a preset the daemon dropped.
 */
const CARD_COLORS: readonly string[] = [t.ok, t.warn, t.err];

function cardColor(index: number): string {
  return CARD_COLORS[index % CARD_COLORS.length];
}

/**
 * The width of one card in the wide layout.
 *
 * <p>The row has to fit the terminal, and the terminal width is the CLIENT's
 * to know -- but the NUMBER of cards is the daemon's.  So the width is
 * derived from the count, not assumed to be three.
 */
function cardWidth(count: number): number {
  if (count <= 0) return 24;
  return Math.max(18, Math.min(28, Math.floor(94 / count) - 2));
}

export const PresetSelector: React.FC<PresetSelectorProps> = ({
  presets,
  active = null,
  onApply,
  compact = false,
  initialIndex = 0,
}) => {
  const [highlight, setHighlight] = React.useState(() => {
    // If a preset is already active, default the highlight to
    // that card so the user sees the relationship.
    if (active) {
      const idx = presets.findIndex((p) => p.id === active);
      if (idx >= 0) return idx;
    }
    return initialIndex;
  });

  useInput((input, key) => {
    // Nothing to pick from: the daemon published no catalogue.
    if (presets.length === 0) return;
    if (key.return) {
      const p = presets[highlight];
      if (p && onApply) onApply(p.id);
      return;
    }
    if (key.leftArrow || input === "h") {
      setHighlight((h) => (h - 1 + presets.length) % presets.length);
      return;
    }
    if (key.rightArrow || input === "l") {
      setHighlight((h) => (h + 1) % presets.length);
      return;
    }
  });

  if (presets.length === 0) {
    return (
      <Box flexDirection="column" marginTop={1}>
        <Text bold>preset</Text>
        <Text dimColor>this daemon publishes no permission presets</Text>
      </Box>
    );
  }

  if (compact) {
    return (
      <Box flexDirection="column" marginTop={1}>
        <Text bold>preset</Text>
        {presets.map((p, i) => {
          const isHi = i === highlight;
          const isActive = p.id === active;
          return (
            <Box key={p.id} flexDirection="column">
              <Text color={isHi ? "cyan" : undefined} bold={isHi || isActive}>
                {isHi ? "▶ " : "  "}
                {isActive ? "● " : "○ "}
                <Text color={cardColor(i)} bold>
                  {p.id}
                </Text>
                {isActive ? <Text dimColor> (current)</Text> : null}
              </Text>
              <Text dimColor>
                {"    "}
                {p.summary}
              </Text>
            </Box>
          );
        })}
        {onApply ? (
          <Text dimColor>{proseFor("components/permissions/PresetSelector.tsx", "compact")}</Text>
        ) : null}
      </Box>
    );
  }

  const width = cardWidth(presets.length);
  return (
    <Box flexDirection="column" borderStyle="round" borderColor={t.dim} paddingX={1}>
      <Text bold>Permission Presets</Text>
      <Text dimColor>Pick a starting point; you can change grants individually after.</Text>
      <Text> </Text>
      <Box flexDirection="row">
        {presets.map((p, i) => {
          const isHi = i === highlight;
          const isActive = p.id === active;
          const color = cardColor(i);
          return (
            <Box
              key={p.id}
              flexDirection="column"
              borderStyle={isHi ? "double" : "single"}
              borderColor={isHi ? color : t.dim}
              paddingX={1}
              marginRight={1}
              width={width}
            >
              <Box>
                <Text color={color} bold>
                  {p.id}
                </Text>
                {isActive ? <Text dimColor> (current)</Text> : null}
              </Box>
              <Text> </Text>
              <Text>{p.summary}</Text>
              <Text> </Text>
              <Text dimColor>covers:</Text>
              {p.rules.map((rule) => (
                <Text key={`${rule.tool}:${rule.decision}`} dimColor>
                  {" "}
                  · {rule.tool} {rule.decision}
                </Text>
              ))}
              <Text> </Text>
              {onApply ? (
                isActive ? (
                  <Text dimColor>
                    {proseFor("components/permissions/PresetSelector.tsx", "card-applied")}
                  </Text>
                ) : (
                  <Text>
                    <Text color={isHi ? color : undefined} bold>
                      {isHi
                        ? proseFor("components/permissions/PresetSelector.tsx", "card-hi")
                        : proseFor("components/permissions/PresetSelector.tsx", "card-idle")}
                    </Text>
                  </Text>
                )
              ) : null}
            </Box>
          );
        })}
      </Box>
      <Text> </Text>
      <Text dimColor>{hintFor("components/permissions/PresetSelector.tsx")}</Text>
    </Box>
  );
};

export default PresetSelector;
