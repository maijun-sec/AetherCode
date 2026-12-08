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
 * R482: ProfilePicker.
 *
 * The intent-profile override: the user picks the profile the daemon
 * uses for this session instead of the one the intent classifier infers.
 *
 * ## The component decides NOTHING
 *
 * The rows are the DAEMON's rows (`getState` -> `profiles`, read by
 * `src/profileRows.ts`), including the daemon's own `label` and
 * `description`.  The picker does not carry a catalogue, does not
 * translate a label, and does not decide which profile is "the right
 * one" -- it shows what the daemon published and sends back the
 * daemon's own `name`.
 *
 * The host supplies `current` (the daemon's `profileOverride`; null =
 * "auto", the classifier decides) so the "(current)" badge lights up on
 * the daemon's word or not at all.
 *
 * The first row is the "auto" row -- the absence of an override, which
 * the daemon names in `setProfile`'s own contract.  It is added by
 * `readProfilePickerRows`, so both renderers show the same row in the
 * same words.
 */

import { hintFor } from "../componentKeys.js";
// R388m: ONE width rule — column padding is done in terminal CELLS,
// not characters. A CJK glyph is twice as wide as its length.
import { cellWidth, padCells } from "../cellWidth.js";
// R388j — the shell owns the frame; the body owns the content.
import { PanelBody, fitRow, blank } from "./PanelBody.js";
import type { ProfileRow } from "../profileRows.js";
import React, { useEffect, useMemo, useState } from "react";
import { Text, useInput } from "ink";

export interface ProfilePickerProps {
  /**
   * The rows to show. The daemon's own rows, with the "auto" row first
   * (see `readProfilePickerRows`).
   */
  profiles: ReadonlyArray<ProfileRow>;
  /**
   * The override in force -- the daemon's `profileOverride`.  `null`
   * means "auto": the classifier decides, and the "auto" row is the
   * current one.
   */
  current: string | null;
  /** Called with the wire value: a profile name, or "auto". */
  onSelect: (name: string) => void;
  /** Called when the user dismisses the picker. */
  onClose: () => void;
  /** Optional title override. */
  title?: string;
  /** Cap visible rows. Default 10. */
  maxVisible?: number;
  /**
   * R388j: the CONTENT width — the cells available between the shell's
   * border columns.
   */
  width?: number;
}

export const ProfilePicker: React.FC<ProfilePickerProps> = ({
  profiles,
  current,
  onSelect,
  onClose,
  title = "Select the intent profile",
  maxVisible = 10,
  width = 76,
}) => {
  // The current row is the one whose NAME the daemon says is in force.
  // "auto" is the daemon's word for "no override", so a null override
  // marks the row named "auto" -- not "the first row".
  const currentName = useMemo(() => {
    if (!current) return null;
    const hit = profiles.find((p) => p.name === current);
    return hit ? hit.name : current;
  }, [profiles, current]);

  const initial = useMemo(() => {
    if (!currentName) return 0;
    const idx = profiles.findIndex((p) => p.name === currentName);
    return idx >= 0 ? idx : 0;
  }, [profiles, currentName]);
  const [highlight, setHighlight] = useState(initial);

  // Clamp highlight when the catalogue shrinks.
  useEffect(() => {
    if (highlight >= profiles.length) {
      setHighlight(Math.max(0, profiles.length - 1));
    }
  }, [profiles.length, highlight]);

  useInput((input, key) => {
    if (key.escape) {
      onClose();
      return;
    }
    if (key.return) {
      const row = profiles[highlight];
      if (row) onSelect(row.name);
      onClose();
      return;
    }
    if (key.upArrow) {
      setHighlight((h) => (h - 1 + profiles.length) % Math.max(1, profiles.length));
      return;
    }
    if (key.downArrow) {
      setHighlight((h) => (h + 1) % Math.max(1, profiles.length));
      return;
    }
    if (input === "j") {
      setHighlight((h) => (h + 1) % Math.max(1, profiles.length));
      return;
    }
    if (input === "k") {
      setHighlight((h) => (h - 1 + profiles.length) % Math.max(1, profiles.length));
      return;
    }
  });

  // Scroll window.
  const start = Math.max(
    0,
    Math.min(highlight - Math.floor(maxVisible / 2), Math.max(0, profiles.length - maxVisible)),
  );
  const end = Math.min(profiles.length, start + maxVisible);
  const visible = profiles.slice(start, end);

  // The label column: the daemon's label is Chinese for every real
  // profile, so the gutter is measured in CELLS (R388m) and the name
  // follows in a fixed second column.
  const labelWidth = useMemo(() => {
    let w = 0;
    for (const p of profiles) w = Math.max(w, cellWidth(p.label));
    return Math.min(w, 28);
  }, [profiles]);

  return (
    <PanelBody width={width} title={title}>
      {profiles.length === 0 ? (
        <Text dimColor>{fitRow(" no profiles available", width)}</Text>
      ) : (
        visible.map((p, i) => {
          const realIndex = start + i;
          const isHighlighted = realIndex === highlight;
          const isCurrent = p.name === currentName;
          return (
            <Text key={p.name} wrap="truncate-end">
              <Text color={isHighlighted ? "cyan" : undefined}>{isHighlighted ? "▶ " : "  "}</Text>
              <Text color={isCurrent ? "yellowBright" : undefined}>{isCurrent ? "● " : "  "}</Text>
              <Text bold={isHighlighted}>{padCells(p.label, labelWidth)}</Text>
              <Text dimColor>{" — " + p.name}</Text>
              {isCurrent ? <Text color="yellowBright"> (current)</Text> : null}
              {p.description ? (
                <Text dimColor>
                  {"  " + fitRow(p.description, Math.max(8, width - labelWidth - 12))}
                </Text>
              ) : null}
            </Text>
          );
        })
      )}
      {profiles.length > maxVisible ? (
        <Text dimColor>
          {" "}
          {start + 1}–{end} of {profiles.length}
        </Text>
      ) : null}
      <Text>{blank(width)}</Text>
      <Text dimColor wrap="truncate-end">
        {fitRow(hintFor("components/ProfilePicker.tsx"), width)}
      </Text>
    </PanelBody>
  );
};
