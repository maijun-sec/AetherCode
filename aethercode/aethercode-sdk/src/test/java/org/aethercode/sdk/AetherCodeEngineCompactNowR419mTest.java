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

package org.aethercode.sdk;

import org.aethercode.core.compact.CompactConfig;
import org.aethercode.core.compact.CompactOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419m (A3 + A4): the SDK hands the daemon a compaction it can
 * really run, and the chain it builds carries the SAME band the
 * engine's gate uses.
 *
 * <h2>★ WHY THE CHAIN'S BAND IS CHECKED HERE ★</h2>
 * <p>The chain used to be built with {@code buffer = max(32K,
 * min(64K, ctx/8))} and fired at {@code ctx - buffer} — 168K on a
 * 200K window — while the engine's gate fired at 80K. The gate
 * ANDed with the chain, so the effective trigger was 168K: the
 * declared band never applied and {@code l5Compacts} stayed at 0.
 */
class AetherCodeEngineCompactNowR419mTest {

    @TempDir Path root;

    private AetherCodeEngine newEngine() {
        return new AetherCodeEngine.Builder()
                .cwd(root)
                .tools(List.of())
                .build();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void theChainIsBuiltWithTheConfigBand() {
        AetherCodeEngine engine = newEngine();
        assertThat(engine.compactor())
                .as("the default chain must be the sliding-window compactor")
                .isInstanceOf(org.aethercode.compact.SlidingWindowCompactor.class);
        int band = ((org.aethercode.compact.SlidingWindowCompactor) engine.compactor())
                .triggerTokens();
        assertThat(band)
                .as("the chain must fire at the config's band, not at ctx - buffer")
                .isEqualTo(CompactConfig.triggerFor(200_000));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void compactNowReportsWhatHappened() {
        AetherCodeEngine engine = newEngine();
        // an empty transcript: below any band, nothing to do.
        CompactOutcome out = engine.compactNow(false);
        assertThat(out.compacted()).isFalse();
        assertThat(out.reason()).isNotBlank();
        assertThat(out.beforeMessages()).isEqualTo(0);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void compactNowNeverThrows() {
        AetherCodeEngine engine = newEngine();
        // the summariser would need a real provider; the point is
        // that a missing provider must not take the RPC down.
        CompactOutcome out = engine.compactNow(true);
        assertThat(out).isNotNull();
    }
}
