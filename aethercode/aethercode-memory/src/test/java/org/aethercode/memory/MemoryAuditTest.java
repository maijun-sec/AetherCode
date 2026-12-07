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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MemoryAuditTest {

    private Path tmp;
    private MemoryAudit audit;

    @BeforeEach
    void setUp() throws IOException {
        tmp = Files.createTempDirectory("memory-audit-test-");
        audit = new MemoryAudit(tmp.resolve("audit.log"));
        audit.setEnabled(true);
        MemoryAudit.setInstanceForTesting(audit);
    }

    @AfterEach
    void tearDown() throws IOException {
        MemoryAudit.clearForTesting();
        if (tmp != null) {
            Files.walk(tmp)
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignore) {} });
        }
    }

    @Test
    void writesOneLinePerEvent() throws IOException {
        audit.record(MemoryAudit.Action.WRITE, MemoryScope.USER, "user.name", "fact");
        audit.record(MemoryAudit.Action.READ, MemoryScope.PROJECT, "build.cmd", "rule");
        audit.flush();
        List<String> lines = Files.readAllLines(tmp.resolve("audit.log"));
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("\"action\":\"write\""));
        assertTrue(lines.get(1).contains("\"action\":\"read\""));
    }

    @Test
    void includesScopeKeyAndKind() throws IOException {
        audit.record("agent:mavis", MemoryAudit.Action.WRITE,
                MemoryScope.PROJECT, "ts-rules", "rule", "sess-1",
                MemoryAudit.Decision.ALLOW, Map.of("size", 100));
        audit.flush();
        String line = Files.readString(tmp.resolve("audit.log"));
        assertTrue(line.contains("\"actor\":\"agent:mavis\""));
        assertTrue(line.contains("\"scope\":\"project\""));
        assertTrue(line.contains("\"key\":\"ts-rules\""));
        assertTrue(line.contains("\"kind\":\"rule\""));
        assertTrue(line.contains("\"sourceSessionId\":\"sess-1\""));
        assertTrue(line.contains("\"decision\":\"allow\""));
        assertTrue(line.contains("\"size\":100"));
    }

    @Test
    void disabledWritesNothing() throws IOException {
        audit.setEnabled(false);
        audit.record(MemoryAudit.Action.WRITE, MemoryScope.USER, "k", "fact");
        audit.flush();
        assertFalse(Files.exists(tmp.resolve("audit.log")));
    }

    @Test
    void readRecentReturnsNewestFirst() throws IOException {
        for (int i = 0; i < 5; i++) {
            audit.record(MemoryAudit.Action.WRITE, MemoryScope.USER, "k" + i, "fact");
        }
        audit.flush();
        List<String> recent = audit.readRecent(3);
        assertEquals(3, recent.size());
        // Last written should be first in "newest first"
        assertTrue(recent.get(0).contains("\"key\":\"k4\""));
        assertTrue(recent.get(1).contains("\"key\":\"k3\""));
        assertTrue(recent.get(2).contains("\"key\":\"k2\""));
    }

    @Test
    void actionEnumListsOnlyTheActionsThatHappen() {
        // ★ R425 ★ the enum used to advertise TEN actions while the production
        // path produced three.  Two of them (`share`, `prune`) describe
        // operations this codebase does not perform at all — so they are GONE
        // rather than left behind as a promise.  The eight that remain each
        // have a production producer; the gate
        // `scripts/check-memory-audit-coverage.py` measures that PAIR.
        //
        // ★ R427: `prune` CAME BACK ★ it went away because the hard delete
        // had NO production caller — the method existed and only tests
        // called it.  The `memory/forget` RPC gave that stage an entry
        // point, so the action has a producer and the enum can say it
        // again.  ⇒ THE RULE IS NOT "an action once removed stays
        // removed"; it is "an action must have a producer".
        assertEquals(9, MemoryAudit.Action.values().length);
        assertEquals(
                List.of("read", "write", "delete", "compress", "decay", "recall",
                        "setSensitivity", "tombstone", "prune"),
                java.util.Arrays.stream(MemoryAudit.Action.values())
                        .map(a -> a.wire).toList());
        // Spot-check the wire names
        assertEquals("decay", MemoryAudit.Action.DECAY.wire);
        assertEquals("setSensitivity", MemoryAudit.Action.SET_SENSITIVITY.wire);
        assertEquals("tombstone", MemoryAudit.Action.TOMBSTONE.wire);
        assertEquals("prune", MemoryAudit.Action.PRUNE.wire);
    }
}
