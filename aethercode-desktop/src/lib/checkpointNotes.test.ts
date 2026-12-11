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

import { describe, it, expect } from 'vitest';
import { PREVIEW_LINK_KIND, PREVIEW_NOTE_STATUS, previewNoteText } from './checkpointNotes';

/**
 * R506: the preview's reason is a CODE, and this interface names it.
 *
 * <p>The defect was the daemon's English SENTENCE landing inside a Chinese
 * sentence — 不知道（not restorable）. These cases pin the wording, the
 * absence, and the one rule that matters most: an unknown code is CARRIED
 * UP, never turned into a reason that is merely plausible.
 */
describe('R506: the checkpoint preview reason is a code', () => {
  it('says NOTHING when there is no reason', () => {
    // A preview that IS known has no reason, and an older daemon sent no
    // reason at all. Both mean "no reason to state" — the menu says
    // 不知道 on its own rather than inventing a cause.
    expect(previewNoteText(null, null)).toBeNull();
    expect(previewNoteText(undefined, undefined)).toBeNull();
    expect(previewNoteText('', null)).toBeNull();
  });

  it('names each reason in THIS interface language', () => {
    expect(previewNoteText(PREVIEW_NOTE_STATUS.ALREADY_GONE)).toBe('已经不在了');
    expect(previewNoteText(PREVIEW_NOTE_STATUS.UNREADABLE)).toBe('读不出来');
    expect(previewNoteText(PREVIEW_NOTE_STATUS.NOT_RESTORABLE)).toBe('二进制文件，回退时跳过');
  });

  it('names the kind of link, because the reason has a parameter', () => {
    expect(previewNoteText(PREVIEW_NOTE_STATUS.SKIPPED_LINK, PREVIEW_LINK_KIND.SYMLINK)).toBe(
      '符号链接，回退时跳过',
    );
    expect(previewNoteText(PREVIEW_NOTE_STATUS.SKIPPED_LINK, PREVIEW_LINK_KIND.HARDLINK)).toBe(
      '硬链接，回退时跳过',
    );
    // A link of a kind this build does not know is still a link.
    expect(previewNoteText(PREVIEW_NOTE_STATUS.SKIPPED_LINK, 'future_kind')).toBe('链接，回退时跳过');
  });

  it('carries an UNKNOWN code up verbatim — it is never guessed', () => {
    // A newer daemon may send a reason this build has no words for.
    // Mapping it onto a reason that is merely plausible would be a lie
    // about the file, in the same way R501's unknown `kind` is shown as
    // unknown rather than as "turn".
    const text = previewNoteText('future_reason');
    expect(text).toContain('未知');
    expect(text).toContain('future_reason');
    expect(text).not.toBe('已经不在了');
    expect(text).not.toBe('读不出来');
  });
});
