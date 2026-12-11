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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R506: a preview that could not be computed carries a REASON CODE, not a
 * sentence.
 *
 * <p>★ THE DEFECT ★ the reason used to be English prose ("not restorable",
 * "already gone", "skipped: symlink"). The daemon is not the reader — the
 * desktop is, and its interface is Chinese, so the user read
 * {@code 不知道（not restorable）}: an English phrase inside a Chinese
 * sentence, and a translation made by the wrong party.
 *
 * <p>★ WHY A CODE ★ the reason is a fact about the file; the wording is the
 * renderer's business. A code is one vocabulary that both renderers can
 * read, and a sentence is a translation that only one of them can read.
 *
 * <p>★ WHY THE PARAMETER ★ a link is skipped, but WHICH kind of link is a
 * separate fact — and a new kind of link must not need a new code, so it
 * travels beside the code.
 */
class CodeCheckpointStorePreviewNoteR506Test {

    @Test
    void aSymbolicLinkIsSkippedAndSaysWhichKindItIs(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.SYMLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var preview = store.preview(cp).get(0);
        assertEquals(PreviewNote.SKIPPED_LINK, preview.note(),
                "a link is skipped, and that is its own reason");
        assertEquals("symlink", preview.noteDetail(),
                "which kind of link it is travels as the parameter");
    }

    @Test
    void aHardLinkIsSkippedAndSaysWhichKindItIs(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.HARDLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var preview = store.preview(cp).get(0);
        assertEquals(PreviewNote.SKIPPED_LINK, preview.note());
        assertEquals("hardlink", preview.noteDetail(),
                "the parameter is the kind, so a new kind needs no new code");
    }

    @Test
    void aFileTheSessionCreatedAndThenLostSaysSo(@TempDir Path tmp) throws Exception {
        // The file does not exist when the point is saved, so the session
        // CREATED it — and a restore would delete it. It is still gone, so
        // there is nothing to measure.
        CodeCheckpointStore store = new CodeCheckpointStore(null);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var preview = store.preview(cp).get(0);
        assertEquals(PreviewNote.ALREADY_GONE, preview.note());
        assertNull(preview.noteDetail(),
                "this reason has no parameter");
    }

    @Test
    void aBinaryFileIsNotRestorable(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.bin");
        Files.write(f, new byte[] {0x00, 0x01, 0x02, 0x00});

        CodeCheckpointStore store = new CodeCheckpointStore(null);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.bin")),
                0, 0, tmp, "turn 1");

        var preview = store.preview(cp).get(0);
        assertEquals(PreviewNote.NOT_RESTORABLE, preview.note(),
                "a binary file was never captured, so there is nothing to preview");
    }

    @Test
    void aFileThatTurnsIntoADirectoryIsUnreadable(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        // It is still THERE, but it is no longer a readable file.
        Files.delete(f);
        Files.createDirectory(f);

        var preview = store.preview(cp).get(0);
        assertEquals(PreviewNote.UNREADABLE, preview.note(),
                "it exists, and it cannot be read — those are different facts");
    }

    @Test
    void aPreviewWeCouldComputeCarriesNoReason(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");
        Files.writeString(f, "MODIFIED AND LONGER", StandardCharsets.UTF_8);

        var preview = store.preview(cp).get(0);
        assertTrue(preview.isKnown());
        assertNull(preview.note(),
                "a preview that IS known has no reason to give");
        assertNull(preview.noteDetail());
    }

    @Test
    void theCodesAreTheContractTheRenderersRead() {
        // ★ THE SPELLINGS ARE THE WIRE ★ a renderer maps a code to words,
        // so renaming one silently changes what the menu says. The gate
        // pins the SAME list in Java, in the TUI and in the desktop.
        assertEquals("skipped_link", PreviewNote.SKIPPED_LINK.wire());
        assertEquals("already_gone", PreviewNote.ALREADY_GONE.wire());
        assertEquals("unreadable", PreviewNote.UNREADABLE.wire());
        assertEquals("not_restorable", PreviewNote.NOT_RESTORABLE.wire());
        assertEquals(4, PreviewNote.values().length,
                "a new reason needs a new code AND the renderers' tables");
    }

    private static Message assistantToolUse(String tool, String pathField, String path) {
        return new Message(
                "a-" + tool,
                Role.ASSISTANT,
                List.of(new ContentBlock.ToolUseBlock(
                        "t-" + tool, tool, Map.of(pathField, path))),
                null,
                Map.of());
    }
}
