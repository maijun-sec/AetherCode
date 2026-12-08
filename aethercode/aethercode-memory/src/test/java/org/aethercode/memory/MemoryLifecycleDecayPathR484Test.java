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

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * R484: the decay has ONE automatic trigger, and it never runs on the query
 * thread.
 *
 * <p>★ THE GAP ★ the gap register's row 11 said the decay's throttle had a
 * second trigger path: {@code MemoryLifecycle.onQueryStart} ran the pass
 * INLINE, on the query thread, in addition to the scheduler's periodic tick.
 * The interval itself was honoured (both paths share {@code lastDecayAt}),
 * so the throttle was not broken -- but a pass recomputes the scores over
 * EVERY item in the store, so a query's latency depended on the size of the
 * memory store, and the same work had two owners.
 *
 * <p>★ THE PIN ★ the thread the pass ran on.  That is the whole point of
 * this round, and it has to be observable: the lifecycle exposes it through a
 * package-private seam ({@code lastDecayThreadName()}), the way the CLI's
 * {@code MemoryWiring.setMemoryBaseForTesting} is a seam.
 *
 * <p>★ WHAT MUST NOT CHANGE ★ the query still triggers a decay (the trigger
 * was not deleted -- it was moved), the interval is a budget on PASSES (two
 * queries in one interval ⇒ one pass), and the explicit
 * {@code runPeriodicDecay()} still runs where it was called.
 */
class MemoryLifecycleDecayPathR484Test {

    /** the name of the lifecycle's daemon thread (see the constructor). */
    private static final String SCHEDULER_THREAD = "memory-lifecycle";

    /** the store of the current test -- closed in the teardown, or the
     *  sqlite file stays open and JUnit cannot delete the temp dir. */
    private LayeredMemoryStore store;

    private static LayeredMemoryStore newStore(Path tmp) {
        return new LayeredMemoryStore(
                tmp, "test-agent",
                new SessionMemoryStore(tmp.resolve("sessions.db")),
                new ProjectMemoryCompressor(ProjectMemoryCompressor.NOOP),
                20, 5, true);
    }

    private MemoryLifecycle newLifecycle(Path tmp, long intervalMs) {
        store = newStore(tmp);
        return new MemoryLifecycle("lifecycle-r484", "test-agent", store,
                ForgettingPolicy.defaults(), null,
                new MemoryLifecycle.Config(true, intervalMs, 100, 2000, 1500, 1, true, true));
    }

    /** stop the lifecycle and close the store. */
    private void tearDown(MemoryLifecycle lc) {
        if (lc != null) lc.stop();
        if (store != null) {
            try { store.sessionStore().close(); } catch (Exception ignore) { }
        }
    }

    /** wait for the scheduler thread to run the pass. */
    private static void awaitPass(MemoryLifecycle lc) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (lc.lastDecayThreadName() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(5);
        }
    }

    @Test
    void theQueryThreadDoesNotRunTheDecayPass(@TempDir Path tmp) throws Exception {
        // ★ no start() here: the query path asks the scheduler thread, and
        // that thread exists whether or not the periodic tick was scheduled.
        MemoryLifecycle lc = newLifecycle(tmp, 60_000L);
        try {
            lc.onQueryStart("q");
            awaitPass(lc);

            assertNotNull(lc.lastDecayThreadName(),
                    "★ the query must still trigger a decay pass -- the trigger "
                    + "was MOVED, not deleted");
            assertEquals(SCHEDULER_THREAD, lc.lastDecayThreadName(),
                    "★ the pass must run on the scheduler thread, not on the "
                    + "query thread");
            assertNotEquals(Thread.currentThread().getName(), lc.lastDecayThreadName());
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void twoQueriesInOneIntervalQueueOnePass(@TempDir Path tmp) throws Exception {
        MemoryLifecycle lc = newLifecycle(tmp, 60_000L);
        try {
            lc.onQueryStart("q1");
            lc.onQueryStart("q2");
            awaitPass(lc);
            // give a second pass a chance to show up (it must not)
            Thread.sleep(100);

            assertEquals(1L, lc.stats().decayPasses(),
                    "★ the interval is a budget on PASSES: two queries in one "
                    + "interval, one pass");
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void anExplicitRunRunsOnTheCallersThread(@TempDir Path tmp) {
        MemoryLifecycle lc = newLifecycle(tmp, 60_000L);
        try {
            lc.runPeriodicDecay();

            assertEquals(Thread.currentThread().getName(), lc.lastDecayThreadName(),
                    "the explicit API runs where it was called -- that is the "
                    + "point of an explicit API");
        } finally {
            tearDown(lc);
        }
    }

    @Test
    void theSchedulerTickRunsOnTheSameThread(@TempDir Path tmp) throws Exception {
        MemoryLifecycle lc = newLifecycle(tmp, 30L);
        try {
            lc.start();
            awaitPass(lc);

            assertNotNull(lc.lastDecayThreadName(),
                    "the periodic tick must still run a pass");
            assertEquals(SCHEDULER_THREAD, lc.lastDecayThreadName());
        } finally {
            tearDown(lc);
        }
    }
}
