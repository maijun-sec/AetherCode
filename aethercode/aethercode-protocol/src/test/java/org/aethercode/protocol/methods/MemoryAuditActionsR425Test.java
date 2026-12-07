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
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.Sensitivity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R425 — the {@code memory/setSensitivity} RPC and the audit lines the
 * memory surface owes the log.
 *
 * <p>★ WHY THE RPC HAD TO BE BUILT ★ {@code FileBackedMemory.setSensitivity}
 * had been in the codebase since R230, but NO production path called it:
 * a label could be stored and never changed, so the
 * {@code setSensitivity} audit action had no producer and the
 * {@code PII} / {@code SENSITIVE} labels were values nothing could put
 * on an entry.
 *
 * <p>★ AND WHY THE LABEL IS PARSED STRICTLY ★ {@code Sensitivity.parseOrDefault}
 * answers {@code INTERNAL} for anything it does not recognise — which for
 * a setter means a typo would silently DOWNGRADE a PII entry to internal
 * and let it back into the prompt. The setter must refuse instead.
 */
public class MemoryAuditActionsR425Test {

    private Path tmp;
    private MemoryAudit audit;

    @BeforeEach
    void setUp() throws IOException {
        tmp = Files.createTempDirectory("memory-audit-r425-rpc-");
        MemoryAudit.clearForTesting();
        audit = MemoryAudit.enable(tmp.resolve("mem"));
    }

    @AfterEach
    void tearDown() {
        MemoryAudit.clearForTesting();
    }

    private static LayeredMemoryStore store(Path base) {
        return new LayeredMemoryStore(base, "default", null, null, 20, 5, false);
    }

    private List<String> rows() {
        try {
            Path log = audit.logFile();
            if (!Files.exists(log)) return List.of();
            return Files.readAllLines(log);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void setSensitivity_changesTheLabel_andAuditsIt(@TempDir Path base) {
        LayeredMemoryStore s = store(base);
        FileBackedMemory.MemoryItem item = s.putUser("a user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.setSensitivity(Map.of(
                "scope", "USER", "key", item.id(), "sensitivity", "PII"));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(s.userStore().get(item.id()).orElseThrow().sensitivity())
                .isEqualTo(Sensitivity.PII);
        assertThat(rows()).anyMatch(line ->
                line.contains("\"action\":\"setSensitivity\"") && line.contains(item.id()));
    }

    @Test
    void setSensitivity_refusesAnUnknownLabel_andChangesNothing(@TempDir Path base) {
        LayeredMemoryStore s = store(base);
        FileBackedMemory.MemoryItem item = s.putUser("a user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.setSensitivity(Map.of(
                "scope", "USER", "key", item.id(), "sensitivity", "VERY_SECRET"));

        assertThat(r.get("ok")).isEqualTo(Boolean.FALSE);
        assertThat(s.userStore().get(item.id()).orElseThrow().sensitivity())
                .as("★ a typo must not silently DOWNGRADE a label — parseOrDefault "
                        + "would have answered INTERNAL and let the entry back "
                        + "into the prompt")
                .isEqualTo(Sensitivity.INTERNAL);
    }

    @Test
    void setSensitivity_refusesAnUnknownEntry(@TempDir Path base) {
        LayeredMemoryStore s = store(base);
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.setSensitivity(Map.of(
                "scope", "USER", "key", "no-such-item", "sensitivity", "PII"));

        assertThat(r.get("ok")).isEqualTo(Boolean.FALSE);
    }

    @Test
    void aNamedRead_isAudited(@TempDir Path base) {
        LayeredMemoryStore s = store(base);
        FileBackedMemory.MemoryItem item = s.putUser("a user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        rpc.get(Map.of("scope", "USER", "key", item.id()));

        assertThat(rows()).anyMatch(line ->
                line.contains("\"action\":\"read\"") && line.contains(item.id()));
    }

    @Test
    void aScopeWideRead_isNotAudited_asARead(@TempDir Path base) {
        LayeredMemoryStore s = store(base);
        s.putUser("a user fact", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        rpc.get(Map.of("scope", "USER"));

        assertThat(rows()).noneMatch(line -> line.contains("\"action\":\"read\""));
    }
}
