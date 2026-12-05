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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419b — the memory store's {@code accessCount} needs a writer, or the
 * forgetting policy's frequency term is structurally zero.
 *
 * <p>R419 changed the frequency signal from "the item's age" to "the
 * item's real access counter". That was the right direction, but the
 * counter had <b>no writer</b>: {@code FileBackedMemory.touch(String)}
 * had zero callers in {@code src/main}. So in production every item's
 * {@code accessCount} was 0, the frequency term was 0.0 for every
 * item, and the weight it carries (0.3) never influenced a score.
 *
 * <p>The fix wires the write side. The rule that matters:
 *
 * <ul>
 *   <li>a <b>single-item</b> read IS an access and counts;</li>
 *   <li>a <b>scope-wide</b> read does NOT count. It hands out every
 *       item of the scope, so counting them all would give them
 *       identical counts and make the normalised frequency
 *       {@code log(1+c)/log(1+c)} = 1.0 for every item — a constant,
 *       which is worse than the zero it replaced: it would add 0.3 to
 *       every score and put the soft-delete threshold (0.05) out of
 *       reach again.</li>
 * </ul>
 */
public class MemoryAccessCountR419bTest {

    private static LayeredMemoryStore store(Path base) {
        return new LayeredMemoryStore(base, "default", null, null, 20, 5, false);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> entries(Map<String, Object> r) {
        return (List<Map<String, Object>>) r.get("entries");
    }

    @Test
    void scopeWideRead_doesNotCount_asAnAccess(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        FileBackedMemory.MemoryItem item = s.putUser("the user prefers tabs", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.get(Map.of("scope", "USER"));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(entries(r)).hasSize(1);
        // the whole scope was handed out — that is not an access to
        // THIS item, and counting it would flatten the signal.
        assertThat(s.userStore().get(item.id()).orElseThrow().accessCount()).isZero();
    }

    @Test
    void singleItemRead_counts_asAnAccess(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        FileBackedMemory.MemoryItem item = s.putUser("the user prefers tabs", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.get(Map.of("scope", "USER", "key", item.id()));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(entries(r)).hasSize(1);
        assertThat(s.userStore().get(item.id()).orElseThrow().accessCount()).isEqualTo(1);

        rpc.get(Map.of("scope", "USER", "key", item.id()));
        assertThat(s.userStore().get(item.id()).orElseThrow().accessCount()).isEqualTo(2);
    }

    @Test
    void singleItemRead_ofAnUnknownKey_doesNotTouch(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        FileBackedMemory.MemoryItem item = s.putUser("the user prefers tabs", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.get(Map.of("scope", "USER", "key", "no-such-item"));

        assertThat(entries(r)).isEmpty();
        assertThat(s.userStore().get(item.id()).orElseThrow().accessCount()).isZero();
    }

    @Test
    void projectScope_singleItemRead_counts(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        Path cwd = tmp.resolve("proj");
        FileBackedMemory.MemoryItem item =
                s.publicProjectStore(cwd.toString()).add("a project change", "project", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        Map<String, Object> r = rpc.get(Map.of(
                "scope", "PROJECT", "cwd", cwd.toString(), "key", item.id()));

        assertThat(r.get("ok")).isEqualTo(Boolean.TRUE);
        assertThat(entries(r)).hasSize(1);
        assertThat(s.publicProjectStore(cwd.toString())
                .get(item.id()).orElseThrow().accessCount()).isEqualTo(1);
    }

    @Test
    void storeLevel_touchHelpers_areTheWriteSide(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        FileBackedMemory.MemoryItem user = s.putUser("a user fact", List.of());
        Path cwd = tmp.resolve("proj");
        FileBackedMemory.MemoryItem proj =
                s.publicProjectStore(cwd.toString()).add("a project fact", "project", List.of());

        assertThat(s.touchUser(user.id())).isTrue();
        assertThat(s.touchUser("no-such-item")).isFalse();
        assertThat(s.touchUser(null)).isFalse();
        assertThat(s.userStore().get(user.id()).orElseThrow().accessCount()).isEqualTo(1);

        assertThat(s.touchProject(cwd.toString(), proj.id())).isTrue();
        assertThat(s.touchProject(cwd.toString(), "no-such-item")).isFalse();
        assertThat(s.publicProjectStore(cwd.toString())
                .get(proj.id()).orElseThrow().accessCount()).isEqualTo(1);
    }

    @Test
    void frequencySignal_nowDiscriminates_betweenUsedAndUnusedItems(@TempDir Path tmp) {
        LayeredMemoryStore s = store(tmp);
        FileBackedMemory.MemoryItem used = s.putUser("the user prefers tabs", List.of());
        FileBackedMemory.MemoryItem unused = s.putUser("the project uses maven", List.of());
        MemoryMethods rpc = new MemoryMethods(s);

        // one per-item read: the read item counts, the other does not.
        rpc.get(Map.of("scope", "USER", "key", used.id()));

        ForgettingPolicy policy = ForgettingPolicy.defaults();
        Instant now = Instant.now();
        double fUsed = policy.components(
                s.userStore().get(used.id()).orElseThrow(), 1, now).frequency();
        double fUnused = policy.components(
                s.userStore().get(unused.id()).orElseThrow(), 1, now).frequency();

        assertThat(fUsed).isGreaterThan(fUnused);
        assertThat(fUnused).isZero();
        assertThat(fUsed).isEqualTo(1.0);
    }
}
