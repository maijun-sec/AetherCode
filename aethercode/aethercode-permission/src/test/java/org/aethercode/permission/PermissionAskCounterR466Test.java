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

package org.aethercode.permission;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * R466: the ask counter, and the no-prompter default the descriptions
 * used to state the other way round.
 *
 * <p>★ WHY THE ASK IS COUNTED HERE ★ every ask route ends in one place
 * (the prompter call), so this is the only place where "the user was
 * asked" is a fact rather than an inference. The tool executor cannot
 * count it: by the time the result reaches the executor the question
 * has already been answered.
 *
 * <p>★ THE NO-PROMPTER DEFAULT ★ two comments in this repository used
 * to claim that a missing prompter DENIES the mutating calls. The code
 * has always done the opposite -- it ALLOWS them. A reader who believes
 * the old sentence makes a safety decision on a false premise, so the
 * behaviour is pinned here as well as described.
 */
class PermissionAskCounterR466Test {

    /** a mutating tool (the Tool interface's default isReadOnly is false). */
    private static final Tool MUTATING = Tools.build(new ToolDef(
            "mutate", "mutate something", Map.of(),
            (in, ctx) -> CompletableFuture.completedFuture(Tool.ToolResult.of("ok"))));

    /** a read-only tool. */
    private static final Tool READ_ONLY = new Tool() {
        public String name() { return "read"; }
        public String description() { return "read something"; }
        public Map<String, Object> inputSchema() { return Map.of(); }
        public boolean isReadOnly(Map<String, Object> input) { return true; }
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(ToolResult.of("ok"));
        }
    };

    private static Tool.CallContext contextWith(MetricsCollector metrics) {
        Tool.CallContext ctx = Tool.CallContext.of("s1");
        if (metrics != null) ctx.setExtra(MetricsCollector.EXTRAS_KEY, metrics);
        return ctx;
    }

    @Test
    @DisplayName("R466: asking the user is counted, once")
    void anAskIsCountedOnce() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger asked = new AtomicInteger();
        ToolPermissionPrompter prompter = (tool, input, question) -> {
            asked.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, prompter);

        PermissionResult r = policy.check(MUTATING, Map.of(), contextWith(metrics)).join();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(asked.get()).as("the user was asked exactly once").isEqualTo(1);
        assertThat(metrics.permissionAsks())
                .as("the ask is a fact the snapshot has to carry")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("R466: a read-only tool is never an ask")
    void aReadOnlyToolIsNotAnAsk() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger asked = new AtomicInteger();
        ToolPermissionPrompter prompter = (tool, input, question) -> {
            asked.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, prompter);

        PermissionResult r = policy.check(READ_ONLY, Map.of(), contextWith(metrics)).join();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(asked.get()).as("a read-only tool needs no prompt").isZero();
        assertThat(metrics.permissionAsks()).isZero();
    }

    @Test
    @DisplayName("R466: without a prompter every call is ALLOWED -- the truth, pinned")
    void withoutAPrompterEveryCallIsAllowed() {
        MetricsCollector metrics = new MetricsCollector();
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, null);

        PermissionResult r = policy.check(MUTATING, Map.of(), contextWith(metrics)).join();

        assertThat(r)
                .as("there is nobody to ask, so the call is allowed -- the two "
                        + "comments that said otherwise were wrong")
                .isInstanceOf(PermissionResult.Allow.class);
        assertThat(metrics.permissionAsks())
                .as("nobody was asked, so nothing is counted as an ask")
                .isZero();
    }

    @Test
    @DisplayName("R466: an ask rule is an ask too")
    void anAskRuleIsAnAskToo() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger asked = new AtomicInteger();
        ToolPermissionPrompter prompter = (tool, input, question) -> {
            asked.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        SettingsPermissions sp = SettingsPermissions.empty();
        sp.ask = java.util.List.of(new Rule("mutate", null, null));
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                sp, PermissionMode.BYPASS_PERMISSIONS, prompter);

        PermissionResult r = policy.check(MUTATING, Map.of(), contextWith(metrics)).join();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(asked.get()).as("the ask rule routes through the same prompter").isEqualTo(1);
        assertThat(metrics.permissionAsks()).isEqualTo(1);
    }

    @Test
    @DisplayName("R466: without a collector in the context the ask still happens")
    void withoutACollectorTheAskStillHappens() {
        AtomicInteger asked = new AtomicInteger();
        ToolPermissionPrompter prompter = (tool, input, question) -> {
            asked.incrementAndGet();
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        };
        ProjectPermissionPolicy policy = new ProjectPermissionPolicy(
                SettingsPermissions.empty(), PermissionMode.DEFAULT, prompter);

        PermissionResult r = policy.check(MUTATING, Map.of(), contextWith(null)).join();

        assertThat(r).isInstanceOf(PermissionResult.Allow.class);
        assertThat(asked.get()).as("the counter is an observer, never a gate").isEqualTo(1);
    }
}
