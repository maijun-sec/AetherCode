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

package org.aethercode.core.transcript;

/**
 * R506: WHY A PREVIEW IS UNKNOWN -- A CODE, NOT A SENTENCE.
 *
 * <p>★ THE GAP ★ a checkpoint preview used to carry an English SENTENCE as
 * the reason it could not be computed ("not restorable", "already gone",
 * "skipped: symlink"). The desktop puts that sentence inside a Chinese one,
 * so the user read {@code 不知道（not restorable）} -- an English phrase
 * inside a Chinese interface, with the reason spelled in the wrong language.
 *
 * <p>★ THE FIX'S SHAPE ★ the daemon says WHICH reason (a code) and the
 * renderer says the WORDS. A code is a fact and a sentence is a
 * translation; a translation made by the daemon is a translation into the
 * language the daemon happens to write in, and the desktop is not that
 * language.
 *
 * <p>★ WHY NOT TRANSLATE THE SENTENCES ★ reverse-mapping the English prose
 * back to a reason would put a SECOND copy of the vocabulary next to the
 * first (the prose beside the code), and two copies drift. The code is the
 * only copy; the words belong to the renderer.
 *
 * <p>★ THE PARAMETER ★ one reason needs a parameter: a link is skipped, and
 * WHICH kind of link (symbolic or hard) is a separate fact. It travels
 * beside the code as {@code FilePreview.noteDetail()} -- a parameter, not a
 * second code, so a new kind of link does not need a new code.
 */
public enum PreviewNote {

    /** The path is a link, and the restore will not write through it. */
    SKIPPED_LINK("skipped_link"),

    /** The session created the file, and it is no longer there. */
    ALREADY_GONE("already_gone"),

    /** The file is there, but it cannot be read. */
    UNREADABLE("unreadable"),

    /**
     * The content was never captured (a binary file), so there is nothing
     * to restore and nothing to preview.
     */
    NOT_RESTORABLE("not_restorable");

    private final String wire;

    PreviewNote(String wire) {
        this.wire = wire;
    }

    /** The spelling that travels on the wire. */
    public String wire() {
        return wire;
    }
}
