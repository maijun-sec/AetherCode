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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * R388n: the CODE side of a checkpoint — the files, not just the
 * conversation.
 *
 * <p><b>Why this exists.</b> Claude Code's rewind menu offers two
 * distinct restores:
 *
 * <ul>
 *   <li><b>Restore conversation</b> — roll the transcript back. The
 *       daemon already had that ({@code rewind}).</li>
 *   <li><b>Restore code</b> — put the FILES back the way they were.
 *       The daemon had NOTHING for this: {@link CheckpointStore} (the
 *       pre-existing class) stores {@code List<Message>} and nothing
 *       else, and it is dead code — no production reference.</li>
 * </ul>
 *
 * <p><b>Why the files are snapshotted, and not the git tree.</b>
 * A git-based restore would need a commit per turn (or a stash), and
 * it would restore files the MODEL never touched — including the
 * user's own uncommitted work, which is the one thing a user least
 * wants a "restore" to throw away. This store snapshots <b>only the
 * files the tools wrote</b>, so the restore is exactly scoped to what
 * the session did.
 *
 * <p><b>What a checkpoint holds.</b> For each file the session touched:
 *
 * <ul>
 *   <li>the content <b>before</b> the session touched it, and</li>
 *   <li>whether the file <b>existed</b> before — a file the session
 *       CREATED must be DELETED on restore, not written back with
 *       empty content. (A restore that empties a created file instead
 *       of deleting it leaves a zero-byte file where there was none.)</li>
 * </ul>
 *
 * <p><b>When the snapshot is taken.</b> The snapshot is taken at the
 * moment the checkpoint is CREATED, from the transcript's tool calls —
 * the file's content at that moment is the "before" state, because the
 * tools that would change it have not run yet.
 *
 * <p><b>Text only.</b> Binary files are NOT snapshotted (a byte array
 * per file is a memory cost with no restore benefit the user asked
 * for). A binary file that the session touched is recorded as
 * "not restorable" (the reason code {@code not_restorable}) and the
 * restore reports it, rather than silently
 * leaving it modified.
 *
 * <p><b>Never throws.</b> A missing file, a permission error, a
 * directory where a file was expected — all produce a recorded
 * outcome, never an exception that would abort the whole restore.
 */
/**
 * R407: the store is also the {@link FileTouchRecorder} — it is the one
 * that has to remember what a file looked like before the session's first
 * write to it.
 */
public final class CodeCheckpointStore implements FileTouchRecorder {

    private static final Logger LOG = LoggerFactory.getLogger(CodeCheckpointStore.class);

    /**
     * The tools that CHANGE a file, and the input field that names it.
     *
     * <p>Only the tools that WRITE are listed: a read does not change
     * the working tree, so there is nothing to restore.
     *
     * <p>★ R406: THIS MAP IS ALSO THE COVERAGE CONTRACT ★
     * The checkpoint's file list is derived from the transcript's
     * tool_use blocks through THIS map and nothing else. So this map
     * says exactly which writes a rewind can undo — and the daemon puts
     * that fact on the wire, derived from this same map, so a renderer
     * never has to guess (and the wire can never say more than the
     * implementation does).
     *
     * <p>★ AND THE SHELL IS NOT IN IT ★ The shell is a write channel
     * ({@code echo x > f}, {@code sed -i}) and it is NOT here — a shell
     * call names no file, so there is no path to snapshot. That is not a
     * bug that can be patched; it is the boundary of what this feature
     * can see. The wire says so out loud (R406) instead of letting a
     * menu imply "these are all the files that changed".
     *
     * <p>★ R406: {@code notebook_edit} WAS MISSING ★ It writes a
     * notebook to disk ({@code Files.writeString}) and names it in
     * {@code notebook_path} — the same shape as the other two, and just
     * as fixable. It was absent, so a session that edited a notebook
     * got a checkpoint that did not mention it, and a rewind left the
     * notebook modified. The gate that claimed "these are the tools
     * that change files" was itself wrong.
     */
    private static final Map<String, String> WRITE_TOOLS = Map.of(
            "file_write", "file_path",
            "file_edit", "file_path",
            "notebook_edit", "notebook_path");

    /** A file's saved state. */
    public record FileState(
            Path path,
            /** null = the file did not exist before the session touched it. */
            String content,
            /** true when the file did not exist before. */
            boolean created) {

        /** The label a restore report shows. */
        public String label() {
            return path.getFileName() == null ? path.toString() : path.getFileName().toString();
        }
    }

    /**
     * A checkpoint that was taken at a TURN BOUNDARY — the normal case.
     *
     * <p>R403: the kind is a property of the point, not a decoration. A
     * cancel point records a DIFFERENT thing ("the run was stopped here")
     * than a turn point ("a new turn was about to start here"), and a
     * renderer has to be able to tell them apart.
     */
    public static final String KIND_TURN = "turn";

    /**
     * A checkpoint taken at the moment a run was CANCELLED.
     *
     * <p>Its files hold the HALF-FINISHED state (the working tree as it
     * was when the user hit stop), not the state before the cancelled
     * turn. See {@code docs/R403-checkpoint-persistence-cancel-marking.md}
     * §3.3 for why that distinction is not negotiable.
     */
    public static final String KIND_CANCEL = "cancel";

    /** One checkpoint: a set of files, at a moment. */
    public record Checkpoint(
            String id,
            /** the transcript index this checkpoint sits at. */
            int transcriptIndex,
            /** the user-message ordinal (0-based) this checkpoint sits at. */
            int userMessageIndex,
            /** a one-line summary for the menu. */
            String summary,
            /** R403: {@link #KIND_TURN} or {@link #KIND_CANCEL}. */
            String kind,
            List<FileState> files) {

        /**
         * The pre-R403 shape — a turn-boundary point.
         *
         * <p>Kept so the callers that do not care about the kind stay
         * unchanged, and so a checkpoint written by an older build (which
         * had no kind) still loads as a turn point.
         */
        public Checkpoint(String id, int transcriptIndex, int userMessageIndex,
                String summary, List<FileState> files) {
            this(id, transcriptIndex, userMessageIndex, summary, KIND_TURN, files);
        }

        public boolean isEmpty() {
            return files.isEmpty();
        }

        /** Is this the point where a cancelled run stopped? */
        public boolean isCancelPoint() {
            return KIND_CANCEL.equals(kind);
        }
    }

    /**
     * ★ R419r (A9): WHAT KIND OF LINK A PATH IS ★
     *
     * <p>Two links, two different corruption shapes:
     *
     * <ul>
     *   <li><b>{@link #SYMLINK}</b> — the path is a POINTER to another
     *       file. Writing "the file's old content" through it writes to
     *       the TARGET, and the target is usually OUTSIDE the tree the
     *       session was working in — a dotfile manager links the
     *       project's config to {@code ~/.config}. The restore would
     *       silently change a file the user never pointed the session
     *       at, and the change is invisible in the report.</li>
     *   <li><b>{@link #HARDLINK}</b> — the path is another NAME for a
     *       file that has names elsewhere (pnpm's content-addressed
     *       store is the canonical case). Writing through it rewrites
     *       the shared inode, so "restoring" one project changes every
     *       other project that uses the same package.</li>
     * </ul>
     *
     * <p>★ BOTH ARE SKIPPED, AND THE SKIP IS NAMED ★ The checkpoint
     * post's blind-spot list says Claude Code skips these paths and
     * says "skipped N files". We do the same: the restore refuses the
     * path and reports it, because a restore that quietly writes
     * through a link is the silent-degradation shape.
     */
    public enum LinkKind {
        /** a symbolic link — the path points at another file. */
        SYMLINK,
        /** a hard link — the path is another name for a shared file. */
        HARDLINK;

        /** the spelling the wire uses ("symlink" / "hardlink"). */
        public String wire() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * ★ R419r (A9): A PATH THE RESTORE REFUSED TO TOUCH ★
     *
     * @param label the file's label — the name the restore report shows
     * @param kind why the restore refused it
     */
    public record LinkRefusal(String label, LinkKind kind) { }

    /**
     * ★ R419r (A9): THE ONE QUESTION THE STORE ASKS ABOUT A PATH ★
     *
     * <p>★ WHY A SEAM ★ The hard-link rule needs the platform's link
     * count, and the JDK exposes that only on Unix (through the
     * {@code unix:nlink} view). So the question sits behind an
     * interface: the tests can ask it the way production asks it, on a
     * platform whose JDK cannot answer it — and the store's BEHAVIOUR
     * (skip the path, name it in the report) is verified everywhere.
     *
     * <p>★ "I CANNOT ANSWER" IS NOT "IT IS A LINK" ★ A probe that
     * cannot tell must NOT make the restore skip every file — that
     * would turn "we cannot check" into "the feature is broken". So
     * the answer is either a kind or null, and null means "not a link
     * (as far as we can tell)".
     */
    @FunctionalInterface
    public interface LinkProbe {
        /**
         * @param path the path to judge
         * @return the kind of link, or null when the path is a plain
         *         file (or when the platform cannot say)
         */
        LinkKind kindOf(Path path);
    }

    /** The outcome of a restore. */
    public record RestoreResult(
            List<String> restored,
            List<String> deleted,
            List<String> skipped,
            List<String> failed,
            /**
             * ★ R419r (A9): THE PATHS THE RESTORE REFUSED ★
             *
             * <p>Kept apart from {@code skipped} because "we never
             * captured this file's content" and "we will not write
             * through this link" are DIFFERENT facts, and a report that
             * merges them cannot tell the user which one happened.
             */
            List<LinkRefusal> links) {

        /**
         * The pre-R419r shape — a restore that never met a link.
         *
         * <p>Kept so the callers that do not care about links stay
         * unchanged, the way the {@link Checkpoint} record kept its
         * pre-R403 shape.
         */
        public RestoreResult(List<String> restored, List<String> deleted,
                List<String> skipped, List<String> failed) {
            this(restored, deleted, skipped, failed, List.of());
        }

        public boolean isComplete() {
            return failed.isEmpty();
        }

        public int changed() {
            return restored.size() + deleted.size();
        }

        /**
         * ★ R419r (A9): HOW MANY FILES THE RESTORE DID NOT PUT BACK ★
         *
         * <p>★ THE COUNT THE USER ACTUALLY ASKS FOR ★ "Restored the
         * code, but skipped N files" — N is the files the restore did
         * NOT restore, whatever the reason. A renderer that counts
         * only {@link #skipped()} would report 0 for a session whose
         * only unrestored file was a symlink, which reads as "nothing
         * was skipped" — the exact lie the checkpoint post's blind
         * spot warns about.
         */
        public int skippedTotal() {
            return skipped.size() + links.size();
        }
    }

    /**
     * What restoring one file would change.
     *
     * <p>★ THE UNKNOWN CASE IS A FACT, NOT A ZERO ★ A binary file, a
     * file that cannot be read, a path that is now a directory — the
     * restore SKIPS those, so the honest answer is "I do not know",
     * and saying "0 lines" would be a lie the user could act on.
     *
     * @param name the file's label
     * @param linesNow the file's current line count (-1 = unknown)
     * @param linesDelta how many lines differ from the snapshot
     * @param created the session CREATED the file
     * @param note the REASON CODE, when the preview is unknown (R506: a
     *             code, not a sentence -- the renderer owns the words)
     * @param noteDetail the reason's parameter, when it has one (R506: the
     *                   kind of link, for {@link PreviewNote#SKIPPED_LINK})
     */
    public record FilePreview(
            String name,
            int linesNow,
            int linesDelta,
            boolean created,
            PreviewNote note,
            String noteDetail) {

        /** A preview we could compute. */
        public static FilePreview of(String name, int linesNow, int linesDelta, boolean created) {
            return new FilePreview(name, linesNow, linesDelta, created, null, null);
        }

        /**
         * A preview we could NOT compute — and why.
         *
         * <p>★ R506: THE REASON IS A CODE ★ the daemon used to write an
         * English sentence here, and the desktop dropped that sentence
         * inside a Chinese one ("不知道（not restorable）"). The reason is
         * a fact about the file; the wording is the renderer's business.
         *
         * @param name the file's label
         * @param note the reason code
         * @param noteDetail the reason's parameter, or null
         */
        public static FilePreview unknown(String name, PreviewNote note, String noteDetail) {
            return new FilePreview(name, -1, -1, false, note, noteDetail);
        }

        /** Is this preview known? */
        public boolean isKnown() {
            return note == null;
        }

        /** Would restoring this file change it? */
        public boolean wouldChange() {
            return isKnown() && linesDelta > 0;
        }
    }

    /**
     * The checkpoints, oldest first.
     *
     * <p>★ A LINKED HASH MAP IS AN ACCESS-ORDERED QUEUE ★
     * {@link LinkedHashMap} with {@code accessOrder=false} keeps
     * INSERTION order, and the oldest entry is the FIRST one — so the
     * eviction below can drop the oldest without a second structure.
     */
    private final Map<String, Checkpoint> checkpoints = new LinkedHashMap<>();

    /**
     * R403: the DISK half — null when persistence is off.
     *
     * <p>★ WHY THE STORE OWNS IT ★ The memory and the disk must be
     * evicted by the SAME rule. If the disk kept a different number than
     * the memory, a restart would load a different list than the one the
     * user was just looking at — the menu would "gain" rows the user
     * never saw. So the eviction below touches both.
     */
    private final CheckpointDiskStore disk;

    /**
     * ★ R419r (A9): HOW THE STORE ASKS "IS THIS A LINK?" ★
     *
     * <p>A field rather than a static call, so a test can inject a
     * probe on a platform whose JDK cannot report a link count.
     */
    private final LinkProbe linkProbe;

    /**
     * The default probe: the platform's own answers.
     *
     * <p>★ THE SYMLINK ANSWER IS ALWAYS AVAILABLE ★ a symbolic link is
     * a link whether or not it points at anything, and every platform
     * can say so.
     *
     * <p>★ THE HARD-LINK ANSWER IS NOT ★ the JDK exposes the link count
     * through the {@code unix} view ({@code unix:nlink}), which exists
     * on Linux and macOS and NOT on Windows. There the count is
     * unknown — and an unknown count is NOT "this file has one name".
     */
    private static final LinkProbe DEFAULT_LINK_PROBE = CodeCheckpointStore::detectLink;

    /** the platform's own answer to "what kind of link is this path?". */
    static LinkKind detectLink(Path p) {
        if (p == null) return null;
        if (Files.isSymbolicLink(p)) return LinkKind.SYMLINK;
        // ★ A DIRECTORY IS NOT A HARD LINK ★ on Unix a directory's link
        // count is "2 + the number of sub-directories" — so it is 2 or
        // more for EVERY directory, and reading it as a link count would
        // make every directory a "hard link". The hard-link rule is
        // about a FILE that has more names than one.
        if (!Files.isRegularFile(p)) return null;
        int names = platformLinkCount(p);
        if (names > 1) return LinkKind.HARDLINK;
        return null;
    }

    /** the platform's link count, or -1 when the platform cannot say. */
    private static int platformLinkCount(Path p) {
        try {
            Object v = Files.getAttribute(p, "unix:nlink");
            if (v instanceof Number n) return n.intValue();
        } catch (IOException | RuntimeException ignored) {
            // Windows has no "unix" view; a missing file has no link
            // count; a path we cannot stat has none either. All three
            // mean "cannot answer", which is -1.
        }
        return -1;
    }

    /**
     * ★ R419r (A9): IS THIS PATH A LINK? ★
     *
     * @param p the path to judge
     * @return the kind of link, or null when the path is a plain file
     */
    static LinkKind linkKind(Path p) {
        return linkKind(p, DEFAULT_LINK_PROBE);
    }

    /** the probe-injectable form of {@link #linkKind(Path)}. */
    static LinkKind linkKind(Path p, LinkProbe probe) {
        if (p == null || probe == null) return null;
        try {
            return probe.kindOf(p);
        } catch (RuntimeException ignored) {
            // A probe that throws knows nothing — and a probe that
            // knows nothing must not make the restore skip a file it
            // could have restored.
        }
        return null;
    }

    /**
     * A store with persistence OFF — the pre-R403 behaviour, kept for
     * the CLI path and for the tests that only care about the snapshot
     * semantics.
     */
    public CodeCheckpointStore() {
        this(null);
    }

    /**
     * A store that PERSISTS to {@code diskDir}.
     *
     * @param diskDir the directory that holds this session's checkpoints,
     *                or null to keep everything in memory
     */
    public CodeCheckpointStore(Path diskDir) {
        this(diskDir, DEFAULT_LINK_PROBE);
    }

    /**
     * ★ R419r (A9): THE PROBE-INJECTABLE FORM ★
     *
     * <p>The hard-link rule needs the platform's link count, and the
     * JDK exposes that only on Unix. So the rule sits behind a seam:
     * the tests can ask the question the production code asks, on a
     * platform whose JDK cannot answer it.
     *
     * @param diskDir the directory that holds this session's checkpoints,
     *                or null to keep everything in memory
     * @param probe how the store asks "what kind of link is this path?"
     */
    CodeCheckpointStore(Path diskDir, LinkProbe probe) {
        this.disk = diskDir == null ? null : new CheckpointDiskStore(diskDir);
        this.linkProbe = probe == null ? DEFAULT_LINK_PROBE : probe;
        if (disk != null) {
            // The eviction counter is a property of the DIRECTORY's
            // history, not of this instance's lifetime — a restart that
            // reported zero would claim nothing was ever lost.
            evicted = disk.readEvicted();
        }
    }

    /** The disk store, or null when persistence is off. */
    public CheckpointDiskStore disk() {
        return disk;
    }

    /**
     * How many checkpoints are kept.
     *
     * <p>★ WHY THE STORE MUST BE BOUNDED ★
     *
     * <p>A checkpoint holds a FULL COPY of the content of every file
     * the session has touched so far. So the memory a session's
     * checkpoints take is
     *
     * <pre>
     *   turns x files-touched x file-size
     * </pre>
     *
     * <p>— quadratic in the session's length, and every turn makes it
     * worse. A long session that edits a handful of files would grow
     * the heap without bound, and the daemon would eventually die of
     * {@code OutOfMemoryError} rather than of anything the user could
     * see or act on.
     *
     * <p>★ WHY 64 ★ The rewind menu's window shows at most a dozen
     * entries at a time, so a user can only SEE about a dozen
     * checkpoints anyway. Keeping 64 gives them far more history than
     * any menu can show, while bounding the memory to a fixed
     * multiple of the working set. The eviction is FIFO — the OLDEST
     * checkpoint goes first — because the newest ones are the ones a
     * user rewinds to ("undo the last few things"), and because the
     * oldest is the one whose files are least likely to have changed
     * since.
     */
    public static final int MAX_CHECKPOINTS = 64;

    /**
     * Drop the oldest checkpoints until the store is within its bound.
     *
     * <p>★ SILENTLY, BUT COUNTED ★ The eviction is not logged (the
     * store has no logger) but it IS visible through {@link #size()}
     * and {@link #evictedCount()}, so the daemon can report it rather
     * than have the user discover it as a menu that mysteriously
     * starts at "point 40".
     */
    private void evictIfNeeded() {
        while (checkpoints.size() > MAX_CHECKPOINTS) {
            String oldest = checkpoints.keySet().iterator().next();
            checkpoints.remove(oldest);
            evicted++;
            // ★ THE DISK EVICTS WITH THE MEMORY ★ Same rule, same
            // moment. If the disk kept the evicted point, a restart
            // would resurrect it — the user would see a point they were
            // told had been dropped.
            if (disk != null) disk.delete(oldest);
        }
        if (disk != null && evicted > 0) disk.writeEvicted(evicted);
    }

    /** How many checkpoints have been dropped because the store was full. */
    private long evicted;

    /** How many checkpoints the store currently holds. */
    public int size() {
        return checkpoints.size();
    }

    /**
     * R407: the state of every file BEFORE the session's FIRST write to
     * it.
     *
     * <p>★ WHY THE FIRST TOUCH AND NOT EVERY TOUCH ★ a point's snapshot
     * holds "the content at this moment", so the state before the session
     * first touched a file is the only one that is not already in some
     * point. It is what lets the point BEFORE that turn undo the turn:
     * a file the turn CREATED is recorded as created (the restore deletes
     * it), and a file the turn OVERWROTE is recorded with the content it
     * had (the restore writes it back).
     *
     * <p>Keyed by the normalised absolute path — the same key the
     * transcript scan produces, so the two agree.
     */
    private final Map<Path, FileState> preTouch = new LinkedHashMap<>();

    /**
     * R407: the pre-touches that no point has claimed yet.
     *
     * <p>A pre-touch belongs to the point BEFORE the turn that first
     * touched the file. It is claimed when the next point is taken (that
     * point's predecessor is the one that has to learn it) — see
     * {@link #settlePreTouches()}.
     */
    private final List<FileState> unclaimedPreTouches = new ArrayList<>();

    /**
     * How many checkpoints have been EVICTED over this store's life.
     *
     * <p>★ WHY THE USER SHOULD BE TOLD ★ A menu that silently starts
     * at "point 40" with no explanation looks like the daemon lost the
     * history. The number is what lets the caller say "the 12 oldest
     * points are no longer available" instead of pretending.
     */
    public long evictedCount() {
        return evicted;
    }

    /**
     * The tools that changed files, discovered from the transcript.
     *
     * <p>The scan is over the WHOLE transcript, because a checkpoint
     * at message N must know about every file the session has written
     * so far — otherwise restoring an early checkpoint would leave the
     * later writes in place.
     *
     * @param transcript the session's messages
     * @param cwd the session's working directory (relative paths resolve against it)
     * @return the touched files, in first-touch order
     */
    public static Set<Path> touchedFiles(List<Message> transcript, Path cwd) {
        Set<Path> out = new LinkedHashSet<>();
        if (transcript == null) return out;
        for (Message m : transcript) {
            for (ContentBlock b : m.content()) {
                if (!(b instanceof ContentBlock.ToolUseBlock use)) continue;
                String field = WRITE_TOOLS.get(use.name());
                if (field == null) continue;
                Object raw = use.input() == null ? null : use.input().get(field);
                if (!(raw instanceof String s) || s.isBlank()) continue;
                Path p = Path.of(s);
                if (!p.isAbsolute() && cwd != null) p = cwd.resolve(p);
                out.add(p.normalize());
            }
        }
        return out;
    }

    /**
     * R407: learn what a file looked like BEFORE the session's first
     * write to it.
     *
     * <p>★ THE ONLY TOUCH THAT COUNTS ★ the first one: after it, the
     * file's "before" state is what the point before that turn needs, and
     * every later touch has a point of its own.
     *
     * <p>★ A FILE THAT DID NOT EXIST IS RECORDED AS CREATED ★ so the
     * restore of the point before that turn DELETES it — which is what
     * "undo this turn" means for a file the turn brought into existence.
     *
     * @param path the path about to be written
     */
    @Override
    public void beforeWrite(Path path) {
        if (path == null) return;
        Path key = path.toAbsolutePath().normalize();
        if (preTouch.containsKey(key)) return;
        FileState state = captureState(key);
        preTouch.put(key, state);
        unclaimedPreTouches.add(state);
    }

    /**
     * R407: read a file's current state for the pre-touch record.
     *
     * <p>The same three outcomes the snapshot itself distinguishes: absent
     * (created), a text file (its content), and something the restore
     * cannot handle (binary, a directory, unreadable) — which is recorded
     * as "no content", i.e. skipped on restore.
     */
    private FileState captureState(Path p) {
        try {
            // ★ R419r (A9): THE LINK CHECK COMES FIRST ★ a BROKEN
            // symlink does not "exist" as far as Files.exists is
            // concerned, so checking existence first would record it
            // as "created" — and the restore would then DELETE the
            // user's link. A link is also not the file it points at:
            // its content is the TARGET's content, and putting that
            // back would write the target's bytes somewhere else.
            if (linkKind(p, linkProbe) != null) {
                return new FileState(p, null, false);
            }
            if (!Files.exists(p)) return new FileState(p, null, true);
            if (!Files.isRegularFile(p)) return new FileState(p, null, false);
            byte[] bytes = Files.readAllBytes(p);
            if (isBinary(bytes)) return new FileState(p, null, false);
            return new FileState(p, new String(bytes, StandardCharsets.UTF_8), false);
        } catch (IOException e) {
            return new FileState(p, null, false);
        }
    }

    /**
     * R407: give the files a turn touched for the FIRST time to the point
     * that PRECEDES that turn.
     *
     * <p>★ WHY THE POINT BEFORE THE TURN ★ a point's job is "the tree as
     * it was at this moment". The file the next turn creates did not
     * exist at this moment, so this point has to say so — otherwise
     * restoring it leaves that file behind, and the restore reports
     * nothing at all.
     *
     * <p>★ THE TARGET IS THE LAST TURN POINT ★ not simply the last point:
     * a cancel point sits after the turn it interrupts, and it records the
     * SCENE where the run stopped — the files it must learn belong to the
     * turn point before the cancelled turn.
     *
     * <p>Called from {@link #save} BEFORE the new point is created, so
     * the new point never receives another turn's files.
     */
    private void settlePreTouches() {
        if (unclaimedPreTouches.isEmpty()) return;
        List<FileState> pending = new ArrayList<>(unclaimedPreTouches);
        unclaimedPreTouches.clear();
        Checkpoint target = lastTurnPoint();
        if (target == null) return;
        List<FileState> files = new ArrayList<>(target.files());
        boolean changed = false;
        for (FileState fs : pending) {
            boolean already = false;
            for (FileState known : files) {
                if (known.path().equals(fs.path())) { already = true; break; }
            }
            if (already) continue;
            files.add(fs);
            changed = true;
        }
        if (!changed) return;
        Checkpoint amended = new Checkpoint(target.id(), target.transcriptIndex(),
                target.userMessageIndex(), target.summary(), target.kind(), files);
        // put on an EXISTING key keeps the insertion order (LinkedHashMap
        // in insertion mode), so the menu's numbering does not move.
        checkpoints.put(amended.id(), amended);
        if (disk != null) {
            try {
                disk.save(amended);
            } catch (IOException | RuntimeException e) {
                LOG.warn("R407: could not persist the amended checkpoint {}: {}",
                        amended.id(), e.getMessage());
            }
        }
    }

    /** R407: the last point that is a TURN point (a cancel point is not one). */
    private Checkpoint lastTurnPoint() {
        Checkpoint found = null;
        for (Checkpoint cp : checkpoints.values()) {
            if (!KIND_CANCEL.equals(cp.kind())) found = cp;
        }
        return found;
    }

    /**
     * Take a checkpoint of the files the session has touched SO FAR.
     *
     * <p>The snapshot captures the CURRENT content, which — because the
     * checkpoint is taken at a message boundary BEFORE the next turn's
     * writes — is the "before" state for anything that comes later.
     *
     * @param id the checkpoint's id
     * @param transcript the session's messages
     * @param transcriptIndex the transcript index the checkpoint sits at
     * @param userMessageIndex the user-message ordinal it sits at
     * @param cwd the session's working directory
     * @param summary a one-line summary for the menu
     * @return the checkpoint
     */
    public Checkpoint save(
            String id,
            List<Message> transcript,
            int transcriptIndex,
            int userMessageIndex,
            Path cwd,
            String summary) {
        return save(id, transcript, transcriptIndex, userMessageIndex, cwd, summary,
                KIND_TURN);
    }

    /**
     * Take a checkpoint of the files the session has touched SO FAR.
     *
     * <p>The snapshot captures the CURRENT content, which — because the
     * checkpoint is taken at a message boundary BEFORE the next turn's
     * writes — is the "before" state for anything that comes later.
     *
     * @param id the checkpoint's id
     * @param transcript the session's messages
     * @param transcriptIndex the transcript index the checkpoint sits at
     * @param userMessageIndex the user-message ordinal it sits at
     * @param cwd the session's working directory
     * @param summary a one-line summary for the menu
     * @param kind {@link #KIND_TURN} or {@link #KIND_CANCEL}
     * @return the checkpoint
     */
    public Checkpoint save(
            String id,
            List<Message> transcript,
            int transcriptIndex,
            int userMessageIndex,
            Path cwd,
            String summary,
            String kind) {
        // ★ R407: THE PREVIOUS POINT LEARNS THIS TURN'S NEW FILES ★
        // before the new point exists, so the "last turn point" is the
        // point BEFORE the turn that just ended. That point has to know
        // about the files the turn touched for the first time — otherwise
        // a restore of it undoes nothing and says nothing.
        settlePreTouches();
        List<FileState> files = new ArrayList<>();
        for (Path p : touchedFiles(transcript, cwd)) {
            try {
                // ★ R419r (A9): NEVER SNAPSHOT THROUGH A LINK ★ the
                // content behind a symlink belongs to the TARGET, and
                // the target is usually outside the tree — so a
                // snapshot that holds the target's bytes is a promise
                // the restore cannot keep. The path is recorded as
                // "not restorable" (the reason code
                // {@code not_restorable}) and the restore says so.
                if (linkKind(p, linkProbe) != null) {
                    files.add(new FileState(p, null, false));
                } else if (!Files.exists(p)) {
                    // The file does not exist YET — the tool call that
                    // names it is in the transcript but the write may
                    // not have happened (a denied call, a failed edit).
                    // Record it as "created" so a restore DELETES it.
                    files.add(new FileState(p, null, true));
                } else if (Files.isRegularFile(p)) {
                    byte[] bytes = Files.readAllBytes(p);
                    if (isBinary(bytes)) {
                        // Not restorable — and saying so is better than
                        // writing mangled bytes back.
                        files.add(new FileState(p, null, false));
                    } else {
                        files.add(new FileState(p, new String(bytes, StandardCharsets.UTF_8), false));
                    }
                } else {
                    // A directory — not a file we can restore.
                    files.add(new FileState(p, null, false));
                }
            } catch (IOException e) {
                // Unreadable — record it as unrestorable rather than
                // failing the whole checkpoint.
                files.add(new FileState(p, null, false));
            }
        }
        Checkpoint cp = new Checkpoint(id, transcriptIndex, userMessageIndex, summary,
                kind == null ? KIND_TURN : kind, files);
        checkpoints.put(id, cp);
        // ★ BOUND THE STORE ★ Every checkpoint holds a full copy of
        // every file the session has touched, so an unbounded store is
        // a quadratic memory leak (see MAX_CHECKPOINTS).
        evictIfNeeded();
        // ★ AND PERSIST IT ★ A checkpoint that only exists in the heap
        // dies with the daemon — and with it goes the anchor that says
        // where in the conversation the snapshot was taken (gap G1).
        // Best-effort: a failing write logs at warn and the in-memory
        // point still works.
        if (disk != null) {
            try {
                disk.save(cp);
            } catch (IOException | RuntimeException e) {
                LOG.warn("R403: could not persist checkpoint {}: {}", id, e.getMessage());
            }
        }
        return cp;
    }

    /**
     * R403: load the checkpoints that are on disk into this store.
     *
     * <p>Called when the engine binds to a session (at boot, and whenever
     * the user switches sessions). The points come back OLDEST FIRST —
     * the same order {@link #list()} produces — because the menu numbers
     * its rows by position in that list.
     *
     * <p>★ THE FILES LIST COMES FROM THE DISK, NOT FROM THE TRANSCRIPT ★
     * The old derivation ("which files did the session touch?") scans
     * the transcript's tool_use blocks — and after a restart the
     * transcript is a DIFFERENT transcript. Deriving the set again would
     * return a different answer than the one the snapshot was taken
     * with, and a restore would then quietly restore the wrong files.
     * That is why the whole point — content, position and file list — is
     * saved as one record.
     *
     * @return how many points were loaded
     */
    public int loadFromDisk() {
        if (disk == null) return 0;
        List<Checkpoint> onDisk = disk.loadAll();
        for (Checkpoint cp : onDisk) {
            checkpoints.putIfAbsent(cp.id(), cp);
        }
        return onDisk.size();
    }

    /** The checkpoint with this id. */
    public Optional<Checkpoint> get(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(checkpoints.get(id));
    }

    /** Every checkpoint, in creation order. */
    public List<Checkpoint> list() {
        return new ArrayList<>(checkpoints.values());
    }

    /**
     * Forget every checkpoint.
     *
     * <p>★ THE EVICTION COUNT SURVIVES THE CLEAR ★ The counter says
     * "how many points this session has lost", and a clear does not
     * un-lose them: the memory was freed, and the user still cannot
     * go back to those points.
     */
    public void clear() {
        checkpoints.clear();
        // ★ THE DISK FORGETS TOO ★ Leaving the files behind would mean
        // the next {@link #loadFromDisk()} brings the same points back —
        // a "clear" that un-clears itself.
        if (disk != null) {
            disk.deleteAll();
            // The eviction counter survives the clear — it says how
            // many points this session has LOST, and a clear does not
            // un-lose them. The disk's copy has to agree with the
            // memory's, or the next restart would report a different
            // number than the one the user was just shown.
            disk.writeEvicted(evicted);
        }
    }

    /**
     * Put the files back.
     *
     * <p>A file that did NOT exist before is DELETED — restoring it to
     * an empty file would leave a zero-byte file where the user's tree
     * had none.
     *
     * <p>A file whose content was not captured (binary, unreadable) is
     * SKIPPED and reported — the restore says what it did not do,
     * rather than claiming a clean restore.
     */
    public RestoreResult restore(Checkpoint cp) {
        List<String> restored = new ArrayList<>();
        List<String> deleted = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        List<LinkRefusal> links = new ArrayList<>();
        for (FileState fs : cp.files()) {
            try {
                // ★ R419r (A9): A LINK IS NOT TOUCHED ★ The check is
                // FIRST, before both the delete and the write:
                //
                //  - writing through a symlink writes to its TARGET,
                //    which is usually outside the tree (a dotfile
                //    manager's link), so the restore would change a
                //    file the session never touched;
                //  - writing through a hard link rewrites a shared
                //    inode, so the restore of one project would change
                //    every other project that uses the same package;
                //  - deleting a path that has BECOME a link would
                //    remove the user's link, not the session's file.
                //
                // So the link is refused and NAMED — the report says
                // which path was left alone and why.
                LinkKind kind = linkKind(fs.path(), linkProbe);
                if (kind != null) {
                    links.add(new LinkRefusal(fs.label(), kind));
                    continue;
                }
                if (fs.created()) {
                    if (Files.exists(fs.path())) {
                        Files.delete(fs.path());
                        deleted.add(fs.label());
                    }
                    continue;
                }
                if (fs.content() == null) {
                    skipped.add(fs.label());
                    continue;
                }
                Files.createDirectories(fs.path().getParent());
                Files.writeString(fs.path(), fs.content(), StandardCharsets.UTF_8);
                restored.add(fs.label());
            } catch (IOException | RuntimeException e) {
                failed.add(fs.label() + ": " + e.getMessage());
            }
        }
        return new RestoreResult(restored, deleted, skipped, failed, links);
    }

    /**
     * What a restore of this checkpoint would change, compared with the
     * files as they are NOW.
     *
     * <p>★ WHY THE PREVIEW LIVES HERE ★ The store holds BOTH sides of
     * the comparison: the snapshot it took at that point, and the live
     * file on disk. So it is the only place that can answer "what would
     * restoring this point undo?" without a second copy of the file
     * state somewhere else.
     *
     * <p>★ AND THE COUNTS ARE LINE COUNTS, NOT A DIFF ★ A full diff
     * needs a line-matching algorithm. The daemon already has one
     * ({@code org.aethercode.code.DiffUtils}), but it lives in a
     * different module and this store deliberately depends on nothing —
     * so the preview reports the honest, computable fact: how many LINES
     * differ between the snapshot and the file now. That is a bound on
     * the change, not a diff, and the label says so.
     *
     * <p>★ AND IT NEVER THROWS ★ A file that vanished, turned into a
     * directory, or cannot be read is reported as "unknown", not as an
     * exception that would take the whole menu down. The preview is
     * decoration on a menu; it must never be the reason the menu fails.
     *
     * @param cp the checkpoint
     * @return the per-file preview, in the checkpoint's own order
     */
    public List<FilePreview> preview(Checkpoint cp) {
        List<FilePreview> out = new ArrayList<>();
        if (cp == null) return out;
        for (FileState fs : cp.files()) {
            out.add(previewOne(fs));
        }
        return out;
    }

    /**
     * One file's preview: how many lines differ between the snapshot and
     * the file as it is now.
     *
     * @param fs the file's saved state
     * @return the preview
     */
    private FilePreview previewOne(FileState fs) {
        // ★ R419r (A9): THE PREVIEW MUST NOT PROMISSE A RESTORE THAT
        // WILL NOT HAPPEN ★ a link is skipped by the restore, so "how
        // many lines would change" is not a fact about this path —
        // the answer is "the restore will not touch it".
        LinkKind kind = linkKind(fs.path(), linkProbe);
        if (kind != null) {
            return FilePreview.unknown(fs.label(), PreviewNote.SKIPPED_LINK, kind.wire());
        }
        if (fs.created()) {
            // The session CREATED it, so it did not exist before. If it
            // exists now, restoring DELETES it — which is a change, and
            // the file's whole length is what would go.
            try {
                if (!Files.exists(fs.path())) {
                    return FilePreview.unknown(fs.label(), PreviewNote.ALREADY_GONE, null);
                }
                return FilePreview.of(fs.label(), linesOf(fs.path()), 0, true);
            } catch (IOException | RuntimeException e) {
                return FilePreview.unknown(fs.label(), PreviewNote.UNREADABLE, null);
            }
        }
        if (fs.content() == null) {
            // Binary or unreadable — the restore SKIPS it, so it changes
            // nothing and there is nothing to preview.
            return FilePreview.unknown(fs.label(), PreviewNote.NOT_RESTORABLE, null);
        }
        try {
            if (!Files.exists(fs.path())) {
                // The file is gone now. Restoring would bring it BACK,
                // so the change is the whole snapshot.
                return FilePreview.of(fs.label(), countLines(fs.content()), 0, false);
            }
            int now = linesOf(fs.path());
            int then = countLines(fs.content());
            return FilePreview.of(fs.label(), now, Math.abs(now - then), false);
        } catch (IOException | RuntimeException e) {
            return FilePreview.unknown(fs.label(), PreviewNote.UNREADABLE, null);
        }
    }

    /** How many lines a file on disk has. */
    private static int linesOf(Path p) throws IOException {
        byte[] bytes = Files.readAllBytes(p);
        if (isBinary(bytes)) return -1;
        return countLines(new String(bytes, StandardCharsets.UTF_8));
    }

    /**
     * How many lines a string spans.
     *
     * <p>★ THE SAME RULE AS THE TUI'S ★ An empty string is ZERO lines,
     * and a trailing newline does not start a new one — so "a\n" is ONE
     * line, not two. The rule lives in two languages here, and the gate
     * pins them to each other, because a preview that counts lines
     * differently from the card that reported the change would show the
     * user two different numbers for the same file.
     */
    private static int countLines(String s) {
        if (s == null || s.isEmpty()) return 0;
        String normalised = s.replace("\r\n", "\n");
        return normalised.split("\n", -1).length - (normalised.endsWith("\n") ? 1 : 0);
    }

    /**
     * Is this file's content binary?
     *
     * <p>A NUL byte in the first 8 KB is the conventional test — text
     * files do not contain them.
     */
    static boolean isBinary(byte[] bytes) {
        int limit = Math.min(bytes.length, 8192);
        for (int i = 0; i < limit; i++) {
            if (bytes[i] == 0) return true;
        }
        return false;
    }

    /**
     * The tools that change a file, and the field that names it.
     *
     * <p>Exposed so the daemon and the gate can agree on the list
     * instead of each keeping their own (Lesson 1207).
     *
     * <p>★ R406: AND SO THE WIRE CAN STATE THE COVERAGE ★ The daemon
     * builds the checkpoint wire's coverage note from THIS map, so the
     * note cannot drift away from what the implementation actually
     * snapshots. A hand-written list of "the tools we cover" is a second
     * list, and a second list drifts (R380).
     */
    public static Map<String, String> writeTools() {
        return WRITE_TOOLS;
    }

    /**
     * Is this message a USER message?
     *
     * <p>The checkpoints are anchored on user messages, because that is
     * where the user said something — a checkpoint between two agent
     * turns is not a place the user would ask to return to.
     */
    public static boolean isUserMessage(Message m) {
        return m != null && m.role() == Role.USER;
    }

    /**
     * Is this message a REAL user turn, or a side-note that merely
     * happens to carry {@code Role.USER}?
     *
     * <p>★ This distinction decides where a rewind lands. ★
     *
     * <p>The engine writes several {@code Role.USER} messages that the
     * user never typed:
     *
     * <ul>
     *   <li>{@code kind=session-anchor} — the periodic session anchor
     *       (R719);</li>
     *   <li>{@code kind=compaction-side-note} — the "[compaction] …"
     *       notice;</li>
     *   <li>{@code kind=transcript-trim-side-note} — the R716 trim
     *       notice;</li>
     *   <li>the {@code todo-ask-llm} prompt — the controller's own
     *       question to the model;</li>
     *   <li>the {@code [Resuming after user decision]} note.</li>
     * </ul>
     *
     * <p>★ Counting those as turns is how a "rewind to turn 3" lands on
     * a compaction notice instead of the user's third message. ★ The
     * two must not disagree — so there is ONE rule, here, and every
     * caller uses it.
     *
     * <p>A side-note is recognised by its {@code kind} metadata. A
     * message with NO metadata is a real user turn (the common case:
     * {@code Message.userText} puts {@code Map.of()} there).
     */
    public static boolean isRealUserTurn(Message m) {
        if (!isUserMessage(m)) return false;
        java.util.Map<String, Object> meta = m.metadata();
        if (meta == null || meta.isEmpty()) return true;
        Object kind = meta.get("kind");
        if (kind == null) return true;
        String k = String.valueOf(kind);
        // Every kind the engine writes for a message the USER did not
        // type. A new side-note kind must be added here or it will
        // silently shift every rewind target after it.
        return switch (k) {
            case "session-anchor",
                 "compaction-side-note",
                 "transcript-trim-side-note",
                 "todo-ask-llm",
                 "user-decision-resume",
                 "dedupe-stub" -> false;
            default -> true;
        };
    }

    /**
     * The transcript indices of the REAL user turns, in order.
     *
     * <p>★ ONE list, shared by the checkpoint producer and every
     * consumer that has to land on the same message. ★
     *
     * <p>The checkpoint list numbers its rows by the position in THIS
     * list; the restore and summarise paths resolve the same number
     * back through THIS list. Two independent counts would put a
     * "restore conversation" one message off — a corruption that looks
     * like the feature working.
     *
     * @param transcript the session's messages
     * @return the transcript index of each real user turn, ascending
     */
    public static List<Integer> userTurnIndices(List<Message> transcript) {
        List<Integer> out = new ArrayList<>();
        if (transcript == null) return out;
        for (int i = 0; i < transcript.size(); i++) {
            if (isRealUserTurn(transcript.get(i))) out.add(i);
        }
        return out;
    }

    /**
     * The transcript index of the Nth real user turn (0-based).
     *
     * @param transcript the session's messages
     * @param ordinal the 0-based turn ordinal
     * @return the transcript index, or -1 when there is no such turn
     */
    public static int userTurnIndex(List<Message> transcript, int ordinal) {
        List<Integer> idx = userTurnIndices(transcript);
        if (ordinal < 0 || ordinal >= idx.size()) return -1;
        return idx.get(ordinal);
    }
}
