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

package org.aethercode.cli;

import org.aethercode.core.compact.SnapshotStore;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdk.SessionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419e — the daemon must install the pre-compaction
 * {@link SnapshotStore}, and the "View original" feature must
 * actually WORK afterwards.
 *
 * <p>★ WHAT WAS BROKEN ★ the store existed, the RPCs existed
 * ({@code compact/listSnapshots} / {@code compact/getSnapshot}),
 * the compact path wrote through the store — but NOTHING ever
 * installed one on a production engine. The class javadoc even
 * claimed it was "wired up by {@code AetherCodeEngine} on startup
 * with a default path of {@code <workspace>/.aethercode/snapshots}":
 * the first half was false, the second half described a path
 * nothing chose. So the desktop's "View original" chip had
 * nothing to show — the feature was ADVERTISED and DEAD.
 *
 * <p>★ WHY THIS IS A BEHAVIOUR TEST AND NOT A SOURCE PIN ★ the
 * wiring is a fact about the running daemon: an engine has a
 * store, the manager shares it, the RPC can read a snapshot
 * back. A source pin would confirm the text is in the file; it
 * would not confirm that a snapshot written by the engine comes
 * back out of the RPC. The last case below is the one that
 * matters — it is the user-visible feature, exercised end to
 * end through the same RPC the desktop calls.
 *
 * <p>★ WHY ONE INSTANCE AND NOT ONE PER ENGINE ★ the store
 * keeps its index in MEMORY. Two instances over one directory
 * disagree: the engine that wrote a snapshot knows about it, a
 * sibling engine does not. So the daemon wires ONE instance and
 * shares it with the engines the session manager materialises.
 */
class DaemonRunnerSnapshotStoreR419eTest {

    private static AetherCodeEngine engineWithoutStore(Path cwd) {
        // The same shape DaemonRunner sees on a daemon started
        // without --sessions-dir: no store wired by the builder.
        return new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
    }

    @Test
    void ensureSnapshotStore_installsAStoreAndSharesItWithTheManager(@TempDir Path cwd) {
        AetherCodeEngine engine = engineWithoutStore(cwd);
        SessionManager manager = new SessionManager(id -> engineWithoutStore(cwd));
        assertThat(engine.snapshotStore()).isNull();

        DaemonRunner.ensureSnapshotStore(engine, manager, "test", cwd.resolve("snapshots"));

        SnapshotStore store = engine.snapshotStore();
        assertThat(store).isNotNull();
        assertThat(store.dir()).isEqualTo(cwd.resolve("snapshots"));
        // the manager shares the SAME instance — not an equal one
        assertThat(manager.sharedSnapshotStore()).isSameAs(store);
        // and the engine's own query engine got it, so the
        // pre-flight compact path really writes through it
        assertThat(engine.queryEngine().snapshotStore()).isSameAs(store);
    }

    @Test
    void ensureSnapshotStore_isANoOpWhenAlreadyWired(@TempDir Path cwd) throws Exception {
        Path customDir = Files.createTempDirectory("r419e-custom-");
        SnapshotStore existing = new SnapshotStore(customDir);
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .snapshotStore(existing)
                .tools(List.<Tool>of())
                .build();
        SessionManager manager = new SessionManager(id -> engineWithoutStore(cwd));

        DaemonRunner.ensureSnapshotStore(engine, manager, "test", cwd.resolve("snapshots"));

        assertThat(engine.snapshotStore()).isSameAs(existing);
        assertThat(engine.snapshotStore().dir()).isEqualTo(customDir);
        // an engine that already had a store contributes it as the
        // shared one rather than losing it
        assertThat(manager.sharedSnapshotStore()).isSameAs(existing);
    }

    @Test
    void ensureSnapshotStore_handlesNullEngineGracefully(@TempDir Path cwd) {
        DaemonRunner.ensureSnapshotStore(null, null, "test", cwd.resolve("snapshots"));
    }

    @Test
    void resolveSnapshotsDir_isTheSiblingOfTheSessionsDir(@TempDir Path tmp) {
        Path sessions = tmp.resolve("aethercode").resolve("sessions");
        assertThat(DaemonRunner.resolveSnapshotsDir(sessions))
                .isEqualTo(tmp.resolve("aethercode").resolve("snapshots"));
    }

    @Test
    void resolveSnapshotsDir_fallsBackToTheDefaultSessionsDirectory() {
        // With no AETHERCODE_SESSIONS_DIR the sessions directory
        // is <user.dir>/.aethercode/sessions, so the snapshots
        // directory is <user.dir>/.aethercode/snapshots — the
        // path the (formerly false) class javadoc claimed.
        Path resolved = DaemonRunner.resolveSnapshotsDir();
        assertThat(resolved).isNotNull();
        assertThat(resolved.toString())
                .endsWith(".aethercode" + java.io.File.separator + "snapshots");
        assertThat(resolved.isAbsolute()).isTrue();
    }

    @Test
    void theFactoryBuiltEngineAdoptsTheSharedStore(@TempDir Path cwd) {
        // The session manager materialises a NEW engine per
        // session (createEngine / createSession). If that engine
        // did not adopt the shared store, the snapshot it wrote
        // would live in an index the RPC's engine cannot see —
        // the file would be on disk and the chip would say "no
        // snapshots".
        AetherCodeEngine main = engineWithoutStore(cwd);
        SessionManager manager = new SessionManager(id -> engineWithoutStore(cwd));
        DaemonRunner.ensureSnapshotStore(main, manager, "test", cwd.resolve("snapshots"));
        SnapshotStore shared = manager.sharedSnapshotStore();
        assertThat(shared).isNotNull();

        SessionManager.EngineHandle handle = manager.getOrCreate("session-2");

        assertThat(handle.engine.snapshotStore()).isSameAs(shared);
        assertThat(handle.engine.queryEngine().snapshotStore()).isSameAs(shared);
    }

    @Test
    void aSnapshotWrittenByTheEngineComesBackOutOfTheRpc(@TempDir Path cwd) {
        // ★ THE USER-VISIBLE FEATURE ★ the desktop's "View
        // original" chip calls compact/listSnapshots to decide
        // whether to show itself and compact/getSnapshot to load
        // the original turns. Before R419e both always answered
        // "nothing here" — the chip had nothing to show.
        AetherCodeEngine engine = engineWithoutStore(cwd);
        SessionManager manager = new SessionManager(id -> engineWithoutStore(cwd));
        DaemonRunner.ensureSnapshotStore(engine, manager, "test", cwd.resolve("snapshots"));
        AetherCodeMethods methods = new AetherCodeMethods(engine, manager, n -> { });

        // what the engine's compact path does
        engine.snapshotStore().saveForSession(
                "session-1", 3, "the summary the model saw",
                List.of(Message.userText("pre-compact turn")));

        Map<String, Object> listed = asMap(methods.compactListSnapshots(
                Map.of("sessionId", "session-1")));
        assertThat(listed.get("ok")).isEqualTo(true);
        List<?> snapshots = (List<?>) listed.get("snapshots");
        assertThat(snapshots).hasSize(1);
        Map<String, Object> row = asMap(snapshots.get(0));
        assertThat(row.get("summary")).isEqualTo("the summary the model saw");
        assertThat(row.get("originalMessageCount")).isEqualTo(3);

        Map<String, Object> got = asMap(methods.compactGetSnapshot(
                Map.of("sessionId", "session-1", "compactionIndex", 0)));
        assertThat(got.get("ok")).isEqualTo(true);
        Map<String, Object> snapshot = asMap(got.get("snapshot"));
        List<?> messages = (List<?>) snapshot.get("messages");
        assertThat(messages).hasSize(1);
    }

    @Test
    void theSnapshotSurvivesInTheStoreOnDisk(@TempDir Path cwd) {
        // the file the renderer will later read back has to be
        // there — the store is the daemon's only copy
        AetherCodeEngine engine = engineWithoutStore(cwd);
        SessionManager manager = new SessionManager(id -> engineWithoutStore(cwd));
        DaemonRunner.ensureSnapshotStore(engine, manager, "test", cwd.resolve("snapshots"));

        engine.snapshotStore().saveForSession(
                "session-1", 1, "s", List.of(Message.userText("x")));

        Path file = cwd.resolve("snapshots").resolve("session-1__0.json");
        assertThat(Files.exists(file)).isTrue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }
}
