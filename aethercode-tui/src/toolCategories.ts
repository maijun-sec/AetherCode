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
 * R454 -- the tool-category look, in ONE place.
 *
 * ## Why this file exists
 *
 * The three maps that decide how a tool call LOOKS -- its icon, its
 * colour, and the spinner it shows while it runs -- used to live
 * inside `src/components/ToolCard.tsx`.  That component was the
 * boxed tool card, and the boxed card was replaced by the FLAT row in
 * `src/components/ChatBlocks.tsx` (R389).  The flat row kept drawing
 * the icon and the colour, so it imported the maps from the dead
 * component -- and the dead component stayed alive purely as a
 * container for two constants.
 *
 * ⇒ A file nobody can open was holding the product's only copy of
 * the category look.  The maps move HERE, where the row that draws
 * them can reach them, and the component goes.
 *
 * ## One copy, not two
 *
 * `src/line.ts` (the plain-text renderer) has its own `CAT_ICON` /
 * `CAT_COLOR` maps.  That is a SECOND copy of the same truth, and it
 * is the reason this file does not claim to have unified them: the
 * line renderer picks from a different category type
 * (`LineCategory`) and prints plain text, so it cannot share a
 * `Record<ToolCategory, ...>` without changing what it prints.
 * ⇒ registered, not unified -- see the gap register.
 */

import type { SpinnerName } from "cli-spinners";
import type { ToolCategory } from "./state.js";
import { t, icon } from "./theme.js";

/**
 * The category icon.  The flat chat row draws the same icon the
 * boxed card used to draw, so the two never disagree about what
 * "read" looks like.
 */
export const CATEGORY_ICON: Record<ToolCategory, string> = {
  read: icon.catRead,
  write: icon.catWrite,
  search: icon.catSearch,
  run: icon.catRun,
  agent: icon.catAgent,
  other: icon.catOther,
};

/** The category colour.  Same reasoning as {@link CATEGORY_ICON}. */
export const CATEGORY_COLOR: Record<ToolCategory, string> = {
  read: t.catRead,
  write: t.catWrite,
  search: t.catSearch,
  run: t.catRun,
  agent: t.catAgent,
  other: t.catOther,
};

/**
 * Per-category spinner type.  Each tool *type* gets a spinner
 * variant that feels right for the operation:
 *
 *   - read   -> "dots"    (steady, the model is "looking")
 *   - write  -> "line"    (linear, the model is "writing")
 *   - search -> "arc"     (circular scan)
 *   - run    -> "triangle" (the model is "executing")
 *   - agent  -> "star"    (the model is "delegating")
 *   - other  -> "dots2"   (default)
 *
 * The point is sensory differentiation: a row of running tool calls
 * shows a DIFFERENT spinner for each tool type, so the user can
 * identify what the model is doing without reading the tool name.
 */
export const CATEGORY_SPINNER: Record<ToolCategory, SpinnerName> = {
  read: "dots",
  write: "line",
  search: "arc",
  run: "triangle",
  agent: "star",
  other: "dots2",
};
