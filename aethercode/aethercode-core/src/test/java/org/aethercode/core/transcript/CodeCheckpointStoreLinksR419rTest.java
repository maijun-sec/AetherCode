/*
 * Copyright (c) 2026 maijun
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.transcript;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * R419r (A9): a checkpoint restore must never write THROUGH a link.
 *
 * <p>★ WHY THIS MATTERS MORE THAN IT LOOKS ★ The restore writes "the
 * file's old content" to a PATH. If the path is a symbolic link, the
 * write lands on the link's TARGET — which is usually outside the tree
 * the session was working in (a dotfile manager links the project's
 * config to {@code ~/.config}). The user sees "restored", and their
 * dotfile has silently changed. If the path is a hard link, the write
 * lands on a shared inode — pnpm's content-addressed store is the
 * canonical case — so restoring one project changes every other
 * project that uses the same package.
 *
 * <p>★ WHAT THE CONTRACT IS ★ The checkpoint post's blind-spot list
 * says Claude Code skips these paths and says "skipped N files". So:
 * the restore refuses the path, NAMES it, and the count the user reads
 * includes it.
 *
 * <p>★ THE PLATFORM LIMIT, IN THE TESTS ★ Two of the tests need a real
 * symbolic link, and Windows only lets an unprivileged process create
 * one when Developer Mode is on. Those tests SKIP themselves there
 * (JUnit assumption) instead of pretending to pass — and the store's
 * behaviour is covered on every platform through the injected probe.
 */
class CodeCheckpointStoreLinksR419rTest {

    // ---------------------------------------------------------------
    // The real thing, where the platform allows it.
    // ---------------------------------------------------------------

    @Test
    void aSymlinkIsNotWrittenThrough(@TempDir Path tmp) throws Exception {
        Path target = tmp.resolve("target.txt");
        Files.writeString(target, "ORIGINAL", StandardCharsets.UTF_8);
        Path link = tmp.resolve("link.txt");
        Assumptions.assumeTrue(symlinkOrNull(link, target) != null,
                "this platform cannot create symbolic links (Windows needs Developer Mode)");

        CodeCheckpointStore store = new CodeCheckpointStore();
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "link.txt")),
                0, 0, tmp, "turn 1");

        // The session wrote THROUGH the link — the target changed.
        Files.writeString(target, "MODIFIED", StandardCharsets.UTF_8);

        var result = store.restore(cp);
        assertTrue(result.restored().isEmpty(),
                "the restore must not write through a link: " + result);
        assertEquals(1, result.links().size(),
                "the refused path must be reported: " + result);
        assertEquals("link.txt", result.links().get(0).label());
        assertEquals(CodeCheckpointStore.LinkKind.SYMLINK, result.links().get(0).kind());
        assertEquals("MODIFIED", Files.readString(target, StandardCharsets.UTF_8),
                "the link's TARGET must be untouched by the restore");
    }

    @Test
    void theSnapshotNeverHoldsTheContentBehindALink(@TempDir Path tmp) throws Exception {
        Path target = tmp.resolve("target.txt");
        Files.writeString(target, "ORIGINAL", StandardCharsets.UTF_8);
        Path link = tmp.resolve("link.txt");
        Assumptions.assumeTrue(symlinkOrNull(link, target) != null,
                "this platform cannot create symbolic links (Windows needs Developer Mode)");

        CodeCheckpointStore store = new CodeCheckpointStore();
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "link.txt")),
                0, 0, tmp, "turn 1");

        assertEquals(1, cp.files().size());
        assertNull(cp.files().get(0).content(),
                "a link's target content must not end up in the snapshot");
        assertFalse(cp.files().get(0).created(),
                "a link is not a file the session created");
    }

    @Test
    void theDiskStoreDoesNotWriteThroughALinkPlantedAtTheBlobPath(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("checkpoints");
        Files.createDirectories(dir.resolve("cp1"));
        Path outside = tmp.resolve("outside.txt");
        Files.writeString(outside, "SECRET", StandardCharsets.UTF_8);
        Path blob = dir.resolve("cp1").resolve("0.txt");
        Assumptions.assumeTrue(symlinkOrNull(blob, outside) != null,
                "this platform cannot create symbolic links (Windows needs Developer Mode)");

        var cp = new CodeCheckpointStore.Checkpoint("cp1", 0, 0, "turn 1",
                CodeCheckpointStore.KIND_TURN,
                List.of(new CodeCheckpointStore.FileState(tmp.resolve("a.txt"), "SNAPSHOT", false)));

        CheckpointDiskStore disk = new CheckpointDiskStore(dir);
        assertThrows(IOException.class, () -> disk.save(cp),
                "the write must fail rather than land on the link's target");
        assertEquals("SECRET", Files.readString(outside, StandardCharsets.UTF_8),
                "the planted link's target must be untouched");
    }

    // ---------------------------------------------------------------
    // The behaviour, on every platform.
    // ---------------------------------------------------------------

    @Test
    void aLinkIsSkippedAndNamed(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        // The probe says "this path is a link" — the answer a Windows
        // JDK cannot give about a hard link, and the answer the
        // production code has to act on.
        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.SYMLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        Files.writeString(f, "MODIFIED", StandardCharsets.UTF_8);
        var result = store.restore(cp);

        assertTrue(result.restored().isEmpty(), "a link is not restored: " + result);
        assertEquals(1, result.links().size(), "the link must be named: " + result);
        assertEquals("a.txt", result.links().get(0).label());
        assertEquals(CodeCheckpointStore.LinkKind.SYMLINK, result.links().get(0).kind());
        assertEquals("MODIFIED", Files.readString(f, StandardCharsets.UTF_8),
                "the file behind the link must be untouched");
    }

    @Test
    void theHardLinkKindIsReportedAsItself(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.HARDLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var result = store.restore(cp);
        assertEquals(1, result.links().size());
        assertEquals(CodeCheckpointStore.LinkKind.HARDLINK, result.links().get(0).kind());
        assertEquals("hardlink", result.links().get(0).kind().wire(),
                "the wire spells the kind in lower case");
    }

    @Test
    void theSkipCountIncludesTheLinks(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.SYMLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var result = store.restore(cp);
        assertTrue(result.skipped().isEmpty(),
                "the link is not a 'not restorable' file — it is its own fact");
        assertEquals(1, result.skippedTotal(),
                "the count the user reads must include the links");
    }

    @Test
    void thePreviewSaysTheRestoreWillNotTouchTheLink(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore(null,
                p -> CodeCheckpointStore.LinkKind.SYMLINK);
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");

        var previews = store.preview(cp);
        assertEquals(1, previews.size());
        assertFalse(previews.get(0).isKnown(),
                "a preview that promises a restore that will not happen is a lie");
        // ★ R506: THE REASON IS A CODE, NOT A SENTENCE ★ the note used to
        // be the English prose "skipped: symlink", and the desktop dropped
        // it inside a Chinese sentence. The reason is a code; WHICH link
        // it is travels as the parameter beside it.
        assertEquals(org.aethercode.core.transcript.PreviewNote.SKIPPED_LINK,
                previews.get(0).note(),
                "the reason must be the code, so the renderer can say it in its own language");
        assertEquals("symlink", previews.get(0).noteDetail(),
                "which kind of link it is travels as the parameter");
    }

    @Test
    void aPlainFileIsStillRestored(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        CodeCheckpointStore store = new CodeCheckpointStore();
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");
        Files.writeString(f, "MODIFIED", StandardCharsets.UTF_8);

        var result = store.restore(cp);
        assertEquals(List.of("a.txt"), result.restored(), "the normal case must not regress");
        assertTrue(result.links().isEmpty());
        assertEquals(0, result.skippedTotal());
        assertEquals("ORIGINAL", Files.readString(f, StandardCharsets.UTF_8));
    }

    @Test
    void aPlainFileIsNotALinkOnAnyPlatform(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);
        assertNull(CodeCheckpointStore.linkKind(f),
                "the default probe must not invent a link");
        assertNull(CodeCheckpointStore.linkKind(null));
    }

    @Test
    void aDirectoryIsNotALink(@TempDir Path tmp) throws Exception {
        // ★ On Unix a directory's link count is "2 + the number of
        // sub-directories" ★ — so it is 2 or more for EVERY directory.
        // Reading that as a link count would make every directory a
        // "hard link" and report it as one the restore refused.
        Path dir = tmp.resolve("sub");
        Files.createDirectories(dir);
        assertNull(CodeCheckpointStore.linkKind(dir),
                "a directory is not a hard link");
    }

    @Test
    void aProbeThatThrowsDoesNotSkipTheFile(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("a.txt");
        Files.writeString(f, "ORIGINAL", StandardCharsets.UTF_8);

        // A probe that knows nothing must not turn "we cannot check"
        // into "the feature is broken".
        CodeCheckpointStore store = new CodeCheckpointStore(null, p -> {
            throw new IllegalStateException("cannot say");
        });
        var cp = store.save("cp1",
                List.of(assistantToolUse("file_write", "file_path", "a.txt")),
                0, 0, tmp, "turn 1");
        Files.writeString(f, "MODIFIED", StandardCharsets.UTF_8);

        var result = store.restore(cp);
        assertEquals(List.of("a.txt"), result.restored(),
                "a broken probe must not skip a restorable file");
        assertEquals("ORIGINAL", Files.readString(f, StandardCharsets.UTF_8));
    }

    @Test
    void theOldRestoreResultShapeStillWorks() {
        // The pre-R419r shape — a caller that does not care about links.
        var r = new CodeCheckpointStore.RestoreResult(
                List.of("a.txt"), List.of(), List.of(), List.of());
        assertTrue(r.links().isEmpty());
        assertEquals(0, r.skippedTotal());
        assertTrue(r.isComplete());
        assertEquals(1, r.changed());
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------

    /**
     * @return the link, or null when this platform refuses to create one
     */
    private static Path symlinkOrNull(Path link, Path target) {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            return null;
        }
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
