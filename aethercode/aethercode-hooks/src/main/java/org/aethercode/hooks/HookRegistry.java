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

package org.aethercode.hooks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Tiny in-process hook registry. Run hooks sequentially per kind; the first {@code Block}
 * halts the action.
 *
 * <p>★ R419g: A HOOK CAN NO LONGER HANG THE TURN, AND IT CAN FAIL
 * CLOSED ★ before this round the chain was
 * {@code h.run(ctx).join()} — no deadline, no failure policy. A
 * hook that never returned hung the tool call forever (the
 * dispatch thread waits on it, so the whole turn stops with no
 * error and no timeout), and a hook that THREW was caught by
 * {@code StreamingToolExecutor}, logged, and the call
 * <b>continued</b>. That is fail-open by construction: a
 * guardrail can be disabled by making it slow, and a guardrail
 * that crashes silently lets the action through.
 *
 * <p>⇒ Two knobs, both here:
 * <ul>
 *   <li>{@link #timeoutMs} — how long ONE hook may take. A hook
 *       that overruns is abandoned: the registry stops waiting for
 *       it and discards the verdict it eventually produces. ★ R507:
 *       the hook's own work is <b>not</b> stopped — its future is
 *       not cancelled (nothing in this class cancels it, and a
 *       {@code CompletableFuture} cannot be interrupted anyway), so
 *       a slow hook may still be running in the background after
 *       the deadline. — and what happens NEXT is the
 *       {@link #failClosed} question below: a kind that can refuse
 *       ({@link #canRefuse}) refuses the call and the chain STOPS
 *       there (the hooks after it are not run); every other kind is
 *       skipped and the chain continues with the next hook.</li>
 *   <li>{@link #failClosed} — what happens to a hook that
 *       overran or threw. {@code true} (the default): a hook whose
 *       kind has something to refuse ({@link #canRefuse}) that
 *       could not be consulted REFUSES the call — a guardrail that
 *       cannot answer must not wave the action through.
 *       {@code false}: the old behaviour, the hook is skipped and
 *       the call proceeds.</li>
 * </ul>
 *
 * <p>★ WHY POST HOOKS ARE NOT "CLOSED" ★ a post hook observes
 * or mutates a result that ALREADY EXISTS — there is no action
 * to refuse. Failing one means its mutation is skipped and the
 * tool's own result stands, which is the same outcome as
 * failing open. So the fail-closed rule applies to the kinds
 * listed in {@link #canRefuse(Hook.Kind)}, and the rule is
 * stated in one place ({@link #onHookFailure}) rather than in
 * each caller.
 *
 * <p>★ R502 (H3): THE TABLE AND THE CONSUMER MUST AGREE ★
 * {@code PRE_MODEL_QUERY} gates the model call — the bridge in
 * {@code HookedChatClient} refuses it, so the model is never
 * called — so it HAS an action to refuse, and it belongs in
 * that table next to {@code USER_PROMPT_SUBMIT}. Before this
 * round the table said it had nothing to refuse while the
 * bridge already refused it: two readings of one fact. The
 * consequence was not cosmetic — a {@code PRE_MODEL_QUERY} hook
 * that timed out or threw was SKIPPED (fail-open) even with
 * fail-closed on, so a guardrail could be switched off by making
 * it slow. The table is now the single truth both sides read.
 */
public class HookRegistry {

    private static final Logger LOG = LoggerFactory.getLogger(HookRegistry.class);

    /** Default deadline for ONE hook. */
    public static final long DEFAULT_TIMEOUT_MS = 5_000L;

    private final List<Hook> hooks = new CopyOnWriteArrayList<>();

    /** how long one hook may take. */
    private volatile long timeoutMs = DEFAULT_TIMEOUT_MS;

    /** whether a hook that cannot be consulted refuses the call. */
    private volatile boolean failClosed = true;

    /** set the per-hook deadline (milliseconds). Non-positive
     *  values are ignored. */
    public HookRegistry timeoutMs(long ms) {
        if (ms > 0) this.timeoutMs = ms;
        return this;
    }

    public long timeoutMs() {
        return timeoutMs;
    }

    /** choose what a failed hook does. */
    public HookRegistry failClosed(boolean failClosed) {
        this.failClosed = failClosed;
        return this;
    }

    public boolean failClosed() {
        return failClosed;
    }

    public HookRegistry register(Hook h) {
        hooks.add(h);
        return this;
    }

    /** register a hook only if no instance of the same class
     *  is already present. Returns true if the hook was added,
     *  false if a duplicate was suppressed. Used by
     *  {@code AetherCodeEngine} to add the built-in safety
     *  hooks without doubling up when the caller already wired
     *  their own instance. */
    public boolean registerIfAbsent(Hook h) {
        if (h == null) return false;
        for (Hook existing : hooks) {
            if (existing != null && existing.getClass() == h.getClass()) {
                return false;
            }
        }
        hooks.add(h);
        return true;
    }

    /** snapshot of the registered hooks. Exposed for the
     *  engine's "register built-in if not present" check and
     *  for tests. Returns a defensive copy. */
    public List<Hook> snapshot() {
        return List.copyOf(hooks);
    }

    public CompletableFuture<Hook.Outcome> runAll(Hook.Kind kind, Hook.HookContext ctx) {
        return CompletableFuture.supplyAsync(() -> {
            // short-circuit chain. First Block wins
            // (we halt). A ContinueWithResult is collected
            // from the FIRST hook that returns one — later
            // hooks are not invoked (we'd otherwise have
            // to merge two replacement bodies, which is
            // ambiguous). If multiple hooks want to
            // mutate, the first one registered wins; the
            // prior round era convention is "one mutating hook
            // per tool kind" so this is fine in practice.
            Hook.Outcome pendingMutation = null;
            for (Hook h : hooks) {
                if (h.kind() != kind) continue;
                Hook.Outcome o;
                try {
                    CompletableFuture<Hook.Outcome> f = h.run(ctx);
                    o = (f == null)
                            ? new Hook.Outcome.Continue()
                            : f.get(timeoutMs, TimeUnit.MILLISECONDS);
                } catch (TimeoutException te) {
                    o = onHookFailure(h, kind, "timed out after " + timeoutMs + "ms");
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    o = onHookFailure(h, kind, "interrupted");
                } catch (Exception e) {
                    o = onHookFailure(h, kind, e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : ": " + e.getMessage()));
                }
                // null = "this hook failed and the policy says
                // skip it" — the chain continues.
                if (o == null) continue;
                if (o instanceof Hook.Outcome.Block b) return b;
                if (o instanceof Hook.Outcome.ContinueWithResult cw
                        && pendingMutation == null) {
                    pendingMutation = cw;
                }
            }
            if (pendingMutation != null) return pendingMutation;
            return new Hook.Outcome.Continue();
        });
    }

    /**
     * R419g: what a hook that timed out or threw does.
     *
     * <p>★ R507: THIS SENTENCE USED TO STOP MID-WAY ★ it read
     * "…there the failure means" and then the javadoc ended — a
     * description that does not finish its sentence tells the reader
     * nothing about the very case it was about to describe.
     *
     * @return a {@code Block} (refuse the call) when the policy
     *         says fail closed and there IS an action to refuse;
     *         {@code null} means "skip this hook" (fail open, or a
     *         hook kind that only observes — there the failure means
     *         the hook's verdict is simply missing, and the action
     *         stands as it would have without the hook)
     */
    private Hook.Outcome onHookFailure(Hook h, Hook.Kind kind, String why) {
        String name = h == null ? "hook" : h.getClass().getSimpleName();
        LOG.warn("hook {} failed ({}): {}", name, kind, why);
        if (!failClosed) return null;
        if (!canRefuse(kind)) return null;
        return new Hook.Outcome.Block("hook " + name + " failed (" + why
                + ") — the call is refused (fail-closed). Fix the hook, or set "
                + "\"failClosed\": false in the hooks block of settings.json to allow it.");
    }

    /**
     * ★ WHICH KINDS HAVE AN ACTION TO REFUSE ★
     *
     * <p>R419g's rule was "fail-closed applies to {@code PRE_TOOL_USE}
     * only, because only that kind observes an action that has not
     * happened yet". R419j added the second kind with the same shape:
     * {@code USER_PROMPT_SUBMIT} gates the prompt, and a prompt that
     * is not accepted means the model is never called.
     *
     * <p>★ R502 (H3): {@code PRE_MODEL_QUERY} JOINS THEM ★ it gates
     * the model call in the same way — the bridge in
     * {@code HookedChatClient} turns a {@code Block} into a
     * {@code hook_blocked} run end and the model is never called —
     * so it HAS an action to refuse. It used to be listed here as
     * "annotates a moment, there is nothing to refuse" while the
     * bridge already refused it, which gave the table and the
     * consumer two readings of one fact. The consequence was not
     * cosmetic — a {@code PRE_MODEL_QUERY} hook that timed out or
     * threw was SKIPPED (fail-open) even with fail-closed on, so a
     * guardrail could be switched off by making it slow.
     *
     * <p>Everything else ({@code POST_TOOL_USE}, {@code STOP},
     * {@code SESSION_IDLE}, {@code POST_STREAM_END}) either observes
     * something that already happened or annotates a moment — there
     * is nothing to refuse, so skipping them is the same outcome as
     * failing them open. {@code POST_TOOL_USE} in particular must
     * stay out of this list: the tool has already run by then, so
     * refusing would turn one failed log hook into a failed tool.
     *
     * <p>★ ONE TABLE, TWO READERS ★ this is the single truth about
     * "which kinds can be refused"; the registry's own failure path
     * ({@link #onHookFailure}) and the model-side bridge
     * ({@code HookedChatClient.fire}) both read it, so they cannot
     * drift apart again.
     *
     * @param kind the hook kind
     * @return true when a failure of this kind may be refused
     */
    public static boolean canRefuse(Hook.Kind kind) {
        return kind == Hook.Kind.PRE_TOOL_USE
                || kind == Hook.Kind.USER_PROMPT_SUBMIT
                || kind == Hook.Kind.PRE_MODEL_QUERY;
    }
}
