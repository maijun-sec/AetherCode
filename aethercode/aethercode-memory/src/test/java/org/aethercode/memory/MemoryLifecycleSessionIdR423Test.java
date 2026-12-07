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

import org.aethercode.core.message.Message;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R423 -- the project-memory session-change entries must live in ONE id
 * space with the reader that filters them.
 *
 * <p>The writer recorded the LIFECYCLE's own id (in the daemon: a
 * daemon-scoped {@code "daemon-" + UUID}), while the reader excludes the
 * ENGINE's session id. Two different id spaces on purpose, the filter could
 * never fire, and the session's own summary was injected back at the top of
 * its next prompt -- the "self-write loop" the memory article calls out.
 *
 * <p>These tests pin the CONTRACT, not the implementation: the entry is
 * recorded under the id the engine pushes, and that id is exactly the one
 * the reader excludes.
 */
class MemoryLifecycleSessionIdR423Test {

    private static LayeredMemoryStore newStore(Path tmp) {
        return new LayeredMemoryStore(
                tmp, "test-agent",
                new SessionMemoryStore(tmp.resolve("sessions.db")),
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP),
                20, 5, true);
    }

    private static MemoryLifecycle newLifecycle(LayeredMemoryStore store, String ownId) {
        return new MemoryLifecycle(
                ownId, "test-agent", store,
                ForgettingPolicy.defaults(), null,
                MemoryLifecycle.Config.defaults());
    }

    private static String projectMemoryBody(Path tmp) throws Exception {
        Path file = ProjectMemoryStore.forCwd(tmp.toString(), "test-agent",
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP), 20, 5).file();
        return Files.exists(file) ? Files.readString(file) : "";
    }

    private static void writeOneEntry(MemoryLifecycle lc) {
        lc.onQueryStart("first user prompt");
        lc.onQueryEnd(true, List.of(
                Message.userText("first user prompt"),
                Message.assistantText("completed the thing")), null);
    }

    @Test
    void theEntry_isRecordedUnderTheSessionIdTheEnginePushed(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = newLifecycle(store, "daemon-11111111");
            lc.setProjectCwd(tmp.toString());
            lc.setActiveSessionId("sess-engine-42");

            writeOneEntry(lc);

            String body = projectMemoryBody(tmp);
            assertTrue(body.contains("sess-engine-42"),
                    "the entry must carry the engine's session id:\n" + body);
            assertFalse(body.contains("daemon-11111111"),
                    "the lifecycle's own id must not be what is recorded:\n" + body);
        } finally {
            try { store.sessionStore().close(); } catch (Exception ignore) {}
        }
    }

    @Test
    void theSessionIdThatIsWritten_isTheOneTheReaderExcludes(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = newLifecycle(store, "daemon-11111111");
            lc.setProjectCwd(tmp.toString());
            lc.setActiveSessionId("sess-engine-42");

            writeOneEntry(lc);

            // the reader excludes exactly this id -- so the session's own
            // entry must disappear, and only that session's.
            String excluded = store.readProjectMemoryExcluding(tmp.toString(), "sess-engine-42");
            assertFalse(excluded.contains("completed the thing"),
                    "the session's own entry must be filtered out:\n" + excluded);

            String otherSession = store.readProjectMemoryExcluding(tmp.toString(), "sess-other");
            assertTrue(otherSession.contains("completed the thing"),
                    "another session must still see the entry:\n" + otherSession);
        } finally {
            try { store.sessionStore().close(); } catch (Exception ignore) {}
        }
    }

    @Test
    void withoutAPushedSessionId_theLifecycleOwnIdIsUsed(@TempDir Path tmp) throws Exception {
        // the direct-lifecycle paths (tests, callers with no engine
        // session) have nothing to push -- the lifecycle's own id stays
        // the fallback, so those paths keep working.
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = newLifecycle(store, "session-A");
            lc.setProjectCwd(tmp.toString());

            writeOneEntry(lc);

            String body = projectMemoryBody(tmp);
            assertTrue(body.contains("session-A"),
                    "the fallback must keep the lifecycle's own id:\n" + body);
        } finally {
            try { store.sessionStore().close(); } catch (Exception ignore) {}
        }
    }

    @Test
    void aBlankPushedSessionId_doesNotBlankTheRecord(@TempDir Path tmp) throws Exception {
        LayeredMemoryStore store = newStore(tmp);
        try {
            MemoryLifecycle lc = newLifecycle(store, "session-B");
            lc.setProjectCwd(tmp.toString());
            lc.setActiveSessionId("   ");

            writeOneEntry(lc);

            String body = projectMemoryBody(tmp);
            assertTrue(body.contains("session-B"),
                    "a blank push must not blank the recorded id:\n" + body);
        } finally {
            try { store.sessionStore().close(); } catch (Exception ignore) {}
        }
    }
}
