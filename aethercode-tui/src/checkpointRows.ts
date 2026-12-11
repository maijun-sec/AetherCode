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
 * R501: the checkpoint ROW - the pure part.
 *
 * ## Why this is its own module
 *
 * The row shape was declared TWICE: once in
 * `components/CheckpointMenu.tsx` (for the Ink panel) and once, inline,
 * in `state.ts` (for the store). Two declarations of "a checkpoint" drift
 * - and they did. The daemon put a `kind` on the wire in R403; the
 * desktop rendered it; the TUI's two copies had no room for it. So the
 * TUI could not tell a turn point from a cancel point, even though the
 * daemon had been saying which one it is since R403.
 *
 * R373 already fixed this shape of bug for the workflow list, by moving
 * the row into a leaf module both sides import (`workflowRows.ts` is
 * the precedent, not a new idea). This is the same fix for the same
 * reason, and the same rule applies: the conversion lives here, in a
 * leaf module with no imports, so the gate can import the compiled
 * output and assert on the VALUES instead of pinning the source.
 *
 * ## The kind is the DAEMON's verdict
 *
 * "turn" = "a new turn was about to start here"; "cancel" = "the run
 * was stopped here". They are DIFFERENT points - a cancel point holds
 * the half-finished working tree, a turn point holds the state before
 * the turn - so a renderer has to be able to tell them apart.
 *
 * The renderer DISPLAYS the kind. It never re-derives it from the
 * summary text: reading prose as a contract is R378's failure mode.
 */

import { checkpointPreviewOf, type CheckpointPreview } from "./checkpointPreview.js";

/** The kind of a point at which a turn was about to start. */
export const CHECKPOINT_KIND_TURN = "turn";

/** The kind of a point where a run was CANCELLED. */
export const CHECKPOINT_KIND_CANCEL = "cancel";

/** The kinds this build knows about. */
export type CheckpointKind = typeof CHECKPOINT_KIND_TURN | typeof CHECKPOINT_KIND_CANCEL;

/** One file the checkpoint covers. */
export interface CheckpointFileRow {
  /** The file's absolute path. */
  path: string;
  /** The short label the menu shows. */
  name: string;
  /** Can it be restored? A binary file cannot. */
  restorable: boolean;
  /** Did the session CREATE it? A restore deletes it rather than
   *  writing it back. */
  created: boolean;
}

/** One row of the checkpoint list. */
export interface CheckpointRow {
  /** The checkpoint's id. */
  id: string;
  /** The 0-based user-message ordinal it sits at. */
  userMessageIndex: number;
  /** A one-line summary of the turn. */
  summary: string;
  /** The files this checkpoint covers. */
  files: CheckpointFileRow[];
  /**
   * The daemon's verdict, verbatim.
   *
   * <p>Typed as a plain string on purpose. A NEWER daemon may send a
   * kind this build does not know, and the row has to carry the
   * daemon's word rather than quietly become "turn". The unknown case
   * becomes visible in `checkpointKindLabel`, which is where the label
   * for an unrecognised kind is spelled out.
   */
  kind: string;
  /**
   * What a restore of this point would change.
   *
   * <p>NULL IS A DIFFERENT FACT FROM "NOTHING WOULD CHANGE". A
   * checkpoint with no preview (an older daemon) is not a point where
   * nothing would change - it is a point we know nothing about. So the
   * absent case is null, and the menu says "no preview" rather than
   * showing a zero.
   */
  preview?: CheckpointPreview | null;
}

/**
 * Read the kind off one wire row.
 *
 * <p>ABSENT means "an older daemon". Before R403 every point was a
 * turn point - the store's own pre-R403 constructor defaults the kind
 * to "turn" for exactly that reason - so "turn" is the truthful reading
 * here, not a guess.
 *
 * <p>PRESENT but not a kind this build knows is returned VERBATIM. The
 * caller shows it as unknown; mapping it to "turn" would claim "a new
 * turn starts here" about a point that is something else.
 */
export function checkpointKindOf(raw: unknown): string {
  const r = (raw ?? {}) as Record<string, unknown>;
  const k = r.kind;
  if (typeof k !== "string" || k.trim() === "") return CHECKPOINT_KIND_TURN;
  return k;
}

/** Is this a kind this build can describe in words? */
export function checkpointKindIsKnown(kind: string): boolean {
  return kind === CHECKPOINT_KIND_TURN || kind === CHECKPOINT_KIND_CANCEL;
}

/**
 * The label the menu shows for a kind.
 *
 * <p>ONE copy of the wording: the Ink panel and the line-mode panel
 * both read it, so a point cannot be described one way on screen and
 * another way in the other renderer.
 *
 * <p>The unknown case is a SENTENCE, not a blank and not "turn". A
 * blank would read as "nothing to say here"; "turn" would be a lie.
 *
 * <p>The wording is deliberately SHORT: it goes into a bracketed badge
 * on every row of a narrow panel, where a long phrase would push the
 * user's own summary off the right edge.
 */
export function checkpointKindLabel(kind: string): string {
  if (kind === CHECKPOINT_KIND_CANCEL) return "stopped here";
  if (kind === CHECKPOINT_KIND_TURN) return "turn";
  return `unknown (${kind})`;
}

/**
 * Normalise one checkpoint row from the daemon.
 *
 * <p>The row's `files` are the files the session touched up to that
 * point. Each one says whether it can be restored (`restorable` - a
 * binary file cannot) and whether the session CREATED it (`created` -
 * a restore deletes it rather than writing it back).
 *
 * <p>The `kind` is read with `checkpointKindOf`, so the rule for "what
 * does an absent kind mean" lives in one place and the panel and the
 * store cannot disagree about it.
 *
 * <p>R501: the checkpoint row's normaliser MOVED HERE, to
 * `./checkpointRows.js`. It used to live in `tui.tsx`, next to a SECOND
 * declaration of the row's shape in `state.ts`. Two declarations of "a
 * checkpoint" drifted: the daemon put a `kind` on the wire in R403, the
 * desktop rendered it, and NEITHER TUI copy had room for it. The
 * normaliser, the row type and the kind's wording now live in this one
 * leaf module, which the panel, the store and the line-mode panel all
 * read. (R502: this paragraph moved WITH the function — when R501 left
 * the explanation behind, it ended up documenting the NEXT function in
 * the file, which said nothing about checkpoints at all.)
 */
export function normalizeCheckpointRow(raw: unknown): CheckpointRow {
  const r = (raw ?? {}) as Record<string, unknown>;
  const files = Array.isArray(r.files) ? r.files : [];
  return {
    id: String(r.id ?? ""),
    userMessageIndex: Number(r.userMessageIndex ?? 0) || 0,
    summary: String(r.summary ?? ""),
    files: files.map((f) => {
      const fr = (f ?? {}) as Record<string, unknown>;
      return {
        path: String(fr.path ?? ""),
        name: String(fr.name ?? fr.path ?? "?"),
        restorable: Boolean(fr.restorable),
        created: Boolean(fr.created),
      };
    }),
    // R501: the KIND - the daemon's verdict on what this point is.
    kind: checkpointKindOf(raw),
    // The PREVIEW - what restoring this point would change. Absent is
    // null, and null is NOT "nothing would change": it is a point we
    // know nothing about (an older daemon, or a fetch that predates
    // R388s).
    //
    // `checkpointPreviewOf` OWNS the preview's rules (what an unknown
    // line count is, which counts the daemon published). This module
    // does not re-implement them - a second copy of "how a preview is
    // read" is the drift this whole module exists to remove.
    preview: checkpointPreviewOf(raw),
  };
}
