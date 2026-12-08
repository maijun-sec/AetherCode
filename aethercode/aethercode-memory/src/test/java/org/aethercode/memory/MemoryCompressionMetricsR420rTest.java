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

package org.aethercode.memory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420r (B23): the MEMORY side must have its own counters.
 *
 * <p>★ WHAT THIS PINS ★ before this round the memory-side compression
 * was invisible: it ran, it produced either a model summary or a
 * placeholder line, and nothing anywhere said so. The transcript side
 * has twelve compression counters; the memory side had none.
 *
 * <p>★ WHY THE "BLANK ANSWER" CASES ARE HERE ★ a chat client that
 * answers "" (a provider that swallowed the request) used to write
 * that blank straight into the change block — the line count survived,
 * the content did not, and the tag-only fallback (which at least says
 * how many entries were collapsed) was skipped. A blank is not a
 * summary.
 *
 * <p>★ WHY THE REPORTER IS READ AT CALL TIME ★ the daemon installs it
 * after the store is built; a reporter captured at construction time
 * would be a permanently empty one.
 */
class MemoryCompressionMetricsR420rTest {

    /** A reporter that remembers every outcome it was told about. */
    private static final class Recorder implements MemoryCompressionReporter {
        final List<Event> outcomes = new ArrayList<>();

        @Override
        public void record(Event event) {
            outcomes.add(event);
        }

        int count() { return outcomes.size(); }
        boolean last() { return outcomes.get(outcomes.size() - 1).usedModelSummary(); }
        Event lastEvent() { return outcomes.get(outcomes.size() - 1); }
    }

    // ------------------------------------------------------------------
    // ProjectMemoryStore — the PRODUCTION compression path
    // ------------------------------------------------------------------

    private static Path writeChangeBlock(Path dir, int entries) throws Exception {
        Path file = dir.resolve(ProjectMemoryStore.FILENAME);
        StringBuilder sb = new StringBuilder();
        sb.append(ProjectMemoryStore.PROJECT_INFO_START).append('\n');
        sb.append("# project info\n");
        sb.append(ProjectMemoryStore.PROJECT_INFO_END).append('\n');
        sb.append('\n');
        sb.append(ProjectMemoryStore.SESSION_CHANGES_START).append('\n');
        for (int i = 0; i < entries; i++) {
            sb.append("[s").append(i).append(" 2026-12-04T10:0").append(i).append(":00Z] change ")
              .append(i).append('\n');
        }
        sb.append(ProjectMemoryStore.SESSION_CHANGES_END).append('\n');
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void store_modelSummary_isReportedAsModelSummary(@TempDir Path tmp) throws Exception {
        Path file = writeChangeBlock(tmp, 4);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("a real model summary"));
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 2, /* keepRecent */ 1);
        Recorder rec = new Recorder();
        store.setCompressionReporter(rec);

        var outcome = store.compressNow(1, /* force */ true);

        assertTrue(outcome.compressed(), "the change block should have been compressed");
        assertEquals(1, rec.count(), "exactly one compression must be reported");
        assertTrue(rec.last(), "a model summary must be reported as a model summary");
        assertTrue(Files.readString(file).contains("a real model summary"),
                "the summary must be what landed in the file");
    }

    @Test
    void store_failingModel_isReportedAsTagOnly(@TempDir Path tmp) throws Exception {
        Path file = writeChangeBlock(tmp, 4);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.empty());
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 2, /* keepRecent */ 1);
        Recorder rec = new Recorder();
        store.setCompressionReporter(rec);

        var outcome = store.compressNow(1, /* force */ true);

        assertTrue(outcome.compressed(), "the change block should still be compressed");
        assertEquals(1, rec.count(), "exactly one compression must be reported");
        assertFalse(rec.last(), "a failed model call must be reported as the tag-only fallback");
        assertTrue(Files.readString(file).contains("[compressed:"),
                "the tag-only line must be what landed in the file");
    }

    @Test
    void store_blankModelAnswer_fallsBackToTagOnlyAndCountsAsFallback(@TempDir Path tmp) throws Exception {
        Path file = writeChangeBlock(tmp, 4);
        // A provider that answers "" is not a summary — it used to be
        // written into the file verbatim, keeping the line count and
        // losing the content.
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("   "));
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 2, /* keepRecent */ 1);
        Recorder rec = new Recorder();
        store.setCompressionReporter(rec);

        var outcome = store.compressNow(1, /* force */ true);

        assertTrue(outcome.compressed());
        assertEquals(1, rec.count());
        assertFalse(rec.last(), "a blank answer must count as the tag-only fallback");
        String body = Files.readString(file);
        assertTrue(body.contains("[compressed:"), "the tag-only line must replace the blank");
        assertFalse(body.contains("[s0 2026-12-04T10:00:00Z] change 0"),
                "the collapsed entries must be gone");
    }

    @Test
    void store_withoutCompressor_isReportedAsTagOnly(@TempDir Path tmp) throws Exception {
        Path file = writeChangeBlock(tmp, 4);
        // autoCompress=false hands the store a null compressor; a
        // manual compress then takes the tag-only branch. That is a
        // compression too, and it must be counted.
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, null, /* threshold */ 2, /* keepRecent */ 1);
        Recorder rec = new Recorder();
        store.setCompressionReporter(rec);

        var outcome = store.compressNow(1, /* force */ true);

        assertTrue(outcome.compressed());
        assertEquals(1, rec.count(), "a compression without a compressor must still be reported");
        assertFalse(rec.last(), "no model was reached, so it must count as the tag-only fallback");
    }

    @Test
    void store_noCompression_happens_nothingIsReported(@TempDir Path tmp) throws Exception {
        Path file = writeChangeBlock(tmp, 2);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("summary"));
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 5, /* keepRecent */ 1);
        Recorder rec = new Recorder();
        store.setCompressionReporter(rec);

        var outcome = store.compressNow(1, /* force */ false);

        assertFalse(outcome.compressed(), "under the threshold nothing may be compressed");
        assertEquals(0, rec.count(), "no compression means no report");
    }

    // ------------------------------------------------------------------
    // ProjectMemoryCompressor — the other decision point
    // ------------------------------------------------------------------

    @Test
    void compressor_modelSummary_isReported(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("MEMORY.md");
        Files.writeString(file,
                "[2026-12-04T10:00:00Z] one\n"
              + "[2026-12-04T10:01:00Z] two\n"
              + "[2026-12-04T10:02:00Z] three\n"
              + "[2026-12-04T10:03:00Z] four\n",
                StandardCharsets.UTF_8);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("model summary"));
        Recorder rec = new Recorder();
        compressor.setCompressionReporter(rec);

        var res = compressor.maybeCompress(file, /* threshold */ 2, /* keepRecent */ 1);

        assertTrue(res.compressed());
        assertEquals(1, rec.count());
        assertTrue(rec.last());
    }

    @Test
    void compressor_failingModel_isReportedAsTagOnly(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("MEMORY.md");
        Files.writeString(file,
                "[2026-12-04T10:00:00Z] one\n"
              + "[2026-12-04T10:01:00Z] two\n",
                StandardCharsets.UTF_8);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                ProjectMemoryCompressor.NOOP);
        Recorder rec = new Recorder();
        compressor.setCompressionReporter(rec);

        var res = compressor.maybeCompress(file, /* threshold */ 1, /* keepRecent */ 1);

        assertTrue(res.compressed());
        assertEquals(1, rec.count());
        assertFalse(rec.last());
    }

    @Test
    void noReporterInstalled_compressionStillHappens(@TempDir Path tmp) throws Exception {
        // A memory store built without a reporter still compresses —
        // it just compresses unobserved. This must not throw.
        Path file = writeChangeBlock(tmp, 4);
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("summary"));
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 2, /* keepRecent */ 1);

        var outcome = store.compressNow(1, true);

        assertTrue(outcome.compressed());
    }

    @Test
    void layeredStore_forwardsToItsStores(@TempDir Path tmp) throws Exception {
        // The reporter the daemon installs lives on the LayeredMemoryStore;
        // the per-cwd ProjectMemoryStore it builds must forward to it.
        Path dir = tmp.resolve("proj");
        Files.createDirectories(dir);
        Path sessionDb = tmp.resolve("sessions.db");
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("summary"));
        SessionMemoryStore sessionStore = new SessionMemoryStore(sessionDb);
        try {
            LayeredMemoryStore layered = new LayeredMemoryStore(
                    tmp, "default", sessionStore, compressor,
                    /* threshold */ 2, /* keepRecent */ 1, /* autoCompress */ true);
            Recorder rec = new Recorder();
            layered.setCompressionReporter(rec);

            ProjectMemoryStore store = layered.projectMemoryStore(dir.toString());
            // Append three change lines so the threshold trips.
            store.appendSessionChange("s1", "one");
            store.appendSessionChange("s1", "two");
            store.appendSessionChange("s1", "three");

            assertEquals(1, rec.count(),
                    "the LayeredMemoryStore's reporter must receive the store's compression");
            assertTrue(rec.last());
        } finally {
            // ★ the SQLite handle keeps the file locked — on Windows an
            // open handle means JUnit cannot delete the temp dir.
            sessionStore.close();
        }
    }
}
