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

package org.aethercode.core.cost;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — an UNKNOWN model must not cost $0.
 *
 * <p>The tracker has carried a catch-all "default" price since it was
 * written, but the lookup was an exact match on the model id — so
 * the catch-all was unreachable and every unlisted model priced at
 * exactly zero. A dashboard reading "free" for a model that is not
 * free is worse than no dashboard.
 */
class CostTrackerR419Test {

    @Test
    void anUnknownModelFallsBackToTheDefaultPrice() {
        CostTracker t = new CostTracker();
        double cost = t.costFor("some-model-nobody-listed", 1000, 1000);
        assertThat(cost)
                .as("an unknown model must use the catch-all price, not $0")
                .isGreaterThan(0.0);
    }

    @Test
    void aKnownModelKeepsItsOwnPrice() {
        CostTracker t = new CostTracker();
        // opus is priced higher than the catch-all, so a known model
        // must NOT be silently replaced by the default price.
        double opus = t.costFor("claude-opus-4", 1000, 1000);
        double fallback = t.costFor("who-knows", 1000, 1000);
        assertThat(opus).isGreaterThan(0.0);
        assertThat(opus)
                .as("a listed model's own price must survive the fallback")
                .isGreaterThan(fallback);
    }

    @Test
    void priceForAlsoFallsBack() {
        CostTracker t = new CostTracker();
        assertThat(t.priceFor("who-knows"))
                .as("priceFor must not report 'no price' for an unlisted model")
                .isNotNull();
    }

    @Test
    void aRecordedRunOnAnUnknownModelIsNotFree() {
        CostTracker t = new CostTracker();
        t.record("who-knows", new CostTracker.Usage(2000, 1000));
        CostTracker.Summary s = t.summary();
        assertThat(s.totalCostUsd())
                .as("the dashboard must not read $0 for a real run")
                .isGreaterThan(0.0);
    }
}
