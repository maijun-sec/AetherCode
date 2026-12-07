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

package org.aethercode.protocol.methods;

import org.aethercode.memory.FileBackedMemory;
import org.aethercode.memory.ForgettingPolicy;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.MemoryLifecycle;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R427 — the {@code memory/forget} RPC: the production entry point for
 * BOTH stages of the forgetting pipeline.
 *
 * <p>★ WHY THIS RPC HAD TO BE BUILT ★ the pipeline had two stages — the
 * soft delete (move to {@code .trash/}, recoverable, with a grace window)
 * and the hard delete (irreversible). Only the soft one had a production
 * caller: {@code ForgettingPolicy.prune} was called from TESTS ONLY, so
 * "the hard delete still only shows up in tests" was literally true, and
 * the aggressive sweep ({@code force=true}) had no caller at all. The
 * article's §4.12 row said the execution path "is only missing the hard
 * delete tier" — this RPC is that tier.
 *
 * <p>★ WHY THE POLICY IS NOT COPIED ★ the RPC must judge entries with
 * the SAME thresholds the periodic forgetter uses; a second copy inside
 * the protocol layer would drift, and the two stages would then disagree
 * about which entries qualify. Hence the RPC reaches the LIFECYCLE for
 * the decision.
 *
 * <p>★ WHY EVERY REMOVAL IS NAMED ★ a count cannot answer "which entries
 * were forgotten?" — the audit log gets one line per removed entry, for
 * both stages, and the two stages are DIFFERENT actions (one is
 * recoverable, the other is not).
 */
public class MemoryForgetR427Test {

    @BeforeEach
    void setUp() {
        MemoryAudit.clearForTesting();
    }

    @AfterEach
    void tearDown() {
        MemoryAudit.clearForTesting();
    }

    // ------------------------------------------------------------------
    //  scaffolding
    // ------------------------------------------------------------------

    private static LayeredMemoryStore store(Path base) {
        return new LayeredMemoryStore(base, "default", null, null, 20, 5, false);
    }

    private static MemoryLifecycle lifecycle(LayeredMemoryStore store, MemoryAudit audit,
                                             ForgettingPolicy policy) {
        return new MemoryLifecycle("lifecycle-own-id", "default", store,
                policy == null ? ForgettingPolicy.defaults() : policy,
                audit, MemoryLifecycle.Config.defaults());
    }

    /** {@code n} entries aged {@code ageDays} days, never accessed. */
    private static void writeAgedItems(Path base, int n, int ageDays) throws IOException {
        Path dir = base.resolve("agent-memory").resolve("default");
        Files.createDirectories(dir);
        String when = Instant.now().minus(ageDays, ChronoUnit.DAYS).toString();
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < n; i++) {
            if (i > 0) json.append(',');
            json.append("{\"id\":\"old-").append(i).append("\",\"content\":\"c-")
               .append(i).append("\",\"scope\":\"user\",\"tags\":[],")
               .append("\"createdAt\":\"").append(when).append("\",\"updatedAt\":\"").append(when).append("\",")
               .append("\"sensitivity\":\"INTERNAL\",\"accessCount\":0,")
               .append("\"lastAccessedAt\":\"").append(when).append("\"}");
        }
        json.append(']');
        Files.writeString(dir.resolve("ENTRIES.json"), json.toString());
    }

    private static List<String> rows(MemoryAudit audit) {
        try {
            Path log = audit.logFile();
            if (!Files.exists(log)) return List.of();
            return Files.readAllLines(log);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------
    //  the hard delete — the tier that had NO production caller
    // ------------------------------------------------------------------

    @Test
    void hardDelete_reallyRemovesTheEntries_andWritesOneAuditLineEach(@TempDir Path base)
            throws IOException {
        writeAgedItems(base, 3, 400);
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> r = rpc.forget(Map.of("scope", "USER", "mode", "hard"));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(r.get("forgotten")).isEqualTo(3);
        assertThat((List<?>) r.get("ids")).hasSize(3);
        // ★ THE ENTRY IS REALLY GONE ★ not "marked", not "hidden": gone.
        assertThat(s.userStore().get("old-0")).isEmpty();
        assertThat(s.userStore().get("old-1")).isEmpty();
        assertThat(s.userStore().get("old-2")).isEmpty();
        assertThat(s.userStore().all()).isEmpty();
        // ★ ONE LINE PER ENTRY ★ a total cannot answer "which ones?".
        List<String> prunes = rows(audit).stream()
                .filter(line -> line.contains("\"action\":\"prune\""))
                .toList();
        assertThat(prunes).hasSize(3);
        assertThat(prunes).anyMatch(line -> line.contains("old-0"));
        assertThat(prunes).anyMatch(line -> line.contains("old-1"));
        assertThat(prunes).anyMatch(line -> line.contains("old-2"));
    }

    @Test
    void hardDelete_usesThePolicyThreshold_byDefault(@TempDir Path base) throws IOException {
        // 400 days old, never accessed, no importance tag ⇒ the score is
        // essentially zero, so the POLICY's own threshold (0.01) already
        // qualifies it. The default path is not a no-op waiting for a
        // parameter nobody passes.
        writeAgedItems(base, 1, 400);
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> r = rpc.forget(Map.of("scope", "USER", "mode", "hard"));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(r.get("forgotten")).isEqualTo(1);
        assertThat(s.userStore().all()).isEmpty();
    }

    @Test
    void hardDelete_letsTheCallerPickTheThreshold(@TempDir Path base) {
        // A FRESH entry scores ~0.5 (recency 1.0, no accesses, no
        // importance), so the default threshold keeps it — and a caller
        // who really wants it gone can say so.
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        FileBackedMemory.MemoryItem fresh = s.putUser("a fresh user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> keep = rpc.forget(Map.of("scope", "USER", "mode", "hard"));
        assertThat(keep.get("forgotten")).isEqualTo(0);
        assertThat(s.userStore().get(fresh.id())).isPresent();

        Map<String, Object> wipe = rpc.forget(Map.of(
                "scope", "USER", "mode", "hard", "threshold", 1.0));
        assertThat(wipe.get("forgotten")).isEqualTo(1);
        assertThat(s.userStore().get(fresh.id())).isEmpty();
    }

    // ------------------------------------------------------------------
    //  the soft delete — the recoverable tier, on demand
    // ------------------------------------------------------------------

    @Test
    void softDelete_tombstonesTheEntry_andIsRecoverable(@TempDir Path base) throws IOException {
        writeAgedItems(base, 2, 400);
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> r = rpc.forget(Map.of("scope", "USER", "mode", "soft"));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(r.get("forgotten")).isEqualTo(2);
        // the soft delete REMOVES it from the live pool (that is what
        // makes it stop being recalled) — but it is recoverable.
        assertThat(s.userStore().all()).isEmpty();
        List<String> tombstones = rows(audit).stream()
                .filter(line -> line.contains("\"action\":\"tombstone\""))
                .toList();
        assertThat(tombstones).hasSize(2);
    }

    @Test
    void force_reachesThePolicy_ratherThanBeingIgnored(@TempDir Path base) throws IOException {
        // A SHORT tau makes a 3-day-old entry score below the tombstone
        // threshold while it is still INSIDE the 7-day grace window.
        // That is the only situation in which `force` can change the
        // outcome — and it proves the flag is really passed to the policy.
        writeAgedItems(base, 1, 3);
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        // tau = 1 day ⇒ recency after 3 days ≈ 0.05 ⇒ score ≈ 0.025.
        ForgettingPolicy shortTau = new ForgettingPolicy(
                0.5, 0.3, 0.2,
                24L * 3600 * 1000,
                ForgettingPolicy.DEFAULT_TOMBSTONE_THRESHOLD,
                ForgettingPolicy.DEFAULT_PRUNE_THRESHOLD,
                ForgettingPolicy.DEFAULT_TOMBSTONE_DAYS);
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, shortTau));

        Map<String, Object> gentle = rpc.forget(Map.of("scope", "USER", "mode", "soft"));
        assertThat(gentle.get("forgotten"))
                .as("★ without force the grace window still protects the entry")
                .isEqualTo(0);
        assertThat(s.userStore().all()).hasSize(1);

        Map<String, Object> forced = rpc.forget(Map.of(
                "scope", "USER", "mode", "soft", "force", true));
        assertThat(forced.get("forgotten"))
                .as("★ force=true skips the grace window — it reaches the policy")
                .isEqualTo(1);
        assertThat(s.userStore().all()).isEmpty();
    }

    // ------------------------------------------------------------------
    //  the refusals
    // ------------------------------------------------------------------

    @Test
    void forget_refusesAnOutOfRangeThreshold(@TempDir Path base) {
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        s.putUser("a fresh user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> r = rpc.forget(Map.of(
                "scope", "USER", "mode", "hard", "threshold", 5.0));

        assertThat(r.get("ok")).isEqualTo(Boolean.FALSE);
        assertThat(String.valueOf(r.get("reason"))).contains("threshold");
        assertThat(s.userStore().all())
                .as("a refused call must not delete anything")
                .hasSize(1);
    }

    @Test
    void forget_refusesAnUnknownScope(@TempDir Path base) {
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        MemoryMethods rpc = new MemoryMethods(s);
        rpc.setMemoryLifecycle(lifecycle(s, audit, null));

        Map<String, Object> r = rpc.forget(Map.of("scope", "SESSION", "mode", "hard"));

        assertThat(r.get("ok")).isEqualTo(Boolean.FALSE);
        assertThat(String.valueOf(r.get("reason"))).contains("scope");
    }

    @Test
    void forget_saysSo_whenNoLifecycleIsWired(@TempDir Path base) {
        // ★ AN EXPLICIT REFUSAL, NOT A SILENT NO-OP ★ the RPC judges
        // entries with the LIFECYCLE's policy; with no lifecycle there is
        // no policy to judge with, and the honest answer is "not wired".
        MemoryAudit audit = MemoryAudit.enable(base.resolve("mem"));
        LayeredMemoryStore s = store(base);
        s.putUser("a fresh user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.forget(Map.of("scope", "USER", "mode", "hard"));

        assertThat(r.get("ok")).isEqualTo(Boolean.FALSE);
        assertThat(String.valueOf(r.get("reason"))).contains("lifecycle");
        assertThat(s.userStore().all()).hasSize(1);
    }

    // ------------------------------------------------------------------
    //  both transports
    // ------------------------------------------------------------------

    @Test
    void theStdioDispatcher_answersMemoryForget() {
        JsonRpcDispatcher dispatcher = new JsonRpcDispatcher(msg -> {});
        MemoryMethods rpc = new MemoryMethods(store(Path.of("build", "tmp", "r427-unused")));
        rpc.registerAll(dispatcher);

        assertThat(dispatcher.hasMethod("memory/forget"))
                .as("★ a fix that lands on one transport only is a half-wired fix")
                .isTrue();
    }

    @Test
    void theHttpTransport_routesMemoryForget() {
        String src = readSource("src/main/java/org/aethercode/protocol/http/HttpJsonRpcServer.java",
                "aethercode-protocol/src/main/java/org/aethercode/protocol/http/HttpJsonRpcServer.java");
        assertThat(src).contains("case \"memory/forget\"");
        assertThat(src).contains("m.forget(params)");
    }

    private static String readSource(String... candidates) {
        for (String c : candidates) {
            java.io.File f = new java.io.File(c);
            if (f.exists()) {
                try {
                    return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("source not found under "
                + java.util.Arrays.toString(candidates));
    }
}
