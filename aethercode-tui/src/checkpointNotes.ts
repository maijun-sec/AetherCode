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
 * R506: the checkpoint preview's REASON CODES, and what the TUI calls them.
 *
 * <p>★ WHY THIS FILE EXISTS ★ the daemon used to send the reason as an
 * English SENTENCE ("not restorable"), and the TUI printed that sentence
 * inside its own — so the TUI looked fine while the DESKTOP, whose
 * interface is Chinese, showed 不知道（not restorable）. The reason is a
 * fact about the file; the wording belongs to whoever shows it. The daemon
 * now sends a CODE, and this file says what each code is called here.
 *
 * <p>★ THE CODES ARE A CONTRACT ★ these are the same codes the daemon
 * publishes (`org.aethercode.core.transcript.PreviewNote`), and the gate
 * pins the three lists against each other: a code the daemon never sends is
 * a line of dead wording, and a code the daemon sends that this table
 * misses is a reason the user cannot read.
 *
 * <p>★ AN UNKNOWN CODE IS SHOWN, NOT GUESSED ★ a newer daemon may send a
 * reason this build has no words for. The code is carried up verbatim
 * rather than mapped onto a reason that is merely plausible — the same
 * rule the checkpoint `kind` follows (R501).
 */

/** The reason codes the daemon publishes for an unknown preview. */
export const PREVIEW_NOTE_STATUS = {
  SKIPPED_LINK: "skipped_link",
  ALREADY_GONE: "already_gone",
  UNREADABLE: "unreadable",
  NOT_RESTORABLE: "not_restorable",
} as const;

/** One of the reason codes the daemon publishes. */
export type PreviewNoteStatus = (typeof PREVIEW_NOTE_STATUS)[keyof typeof PREVIEW_NOTE_STATUS];

/** The link kinds the daemon can report as the reason's parameter. */
export const PREVIEW_LINK_KIND = {
  SYMLINK: "symlink",
  HARDLINK: "hardlink",
} as const;

/**
 * What the reason is called in this interface's language.
 *
 * <p>★ NULL IS NOT A REASON ★ a preview that IS known has no reason, and a
 * preview from an OLDER daemon carries no code at all. Both are "no
 * reason", and the line then says "unknown" on its own — it does not
 * invent one. The TUI used to answer "not restorable" for every unknown
 * preview, which was a guess: the file might have been gone, or
 * unreadable, or a link.
 *
 * @param status the daemon's reason code, or null
 * @param detail the reason's parameter (the kind of link), or null
 * @returns the wording, or null when there is no reason to state
 */
export function previewNoteText(status?: string | null, detail?: string | null): string | null {
  if (!status) return null;
  switch (status) {
    case PREVIEW_NOTE_STATUS.SKIPPED_LINK:
      if (detail === PREVIEW_LINK_KIND.SYMLINK) return "symbolic link — the restore skips it";
      if (detail === PREVIEW_LINK_KIND.HARDLINK) return "hard link — the restore skips it";
      return "link — the restore skips it";
    case PREVIEW_NOTE_STATUS.ALREADY_GONE:
      return "already gone";
    case PREVIEW_NOTE_STATUS.UNREADABLE:
      return "cannot be read";
    case PREVIEW_NOTE_STATUS.NOT_RESTORABLE:
      return "binary — the restore skips it";
    default:
      return `unknown reason (${status})`;
  }
}
