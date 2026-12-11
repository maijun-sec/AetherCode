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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * R419j (A10): the chat client that FIRES the two model-side hook kinds.
 *
 * <h2>★ THE DEFECT THIS FIXES ★</h2>
 * <p>{@link Hook.Kind#PRE_MODEL_QUERY} and {@link Hook.Kind#POST_STREAM_END}
 * were <b>declared but never dispatched</b>. The enum's own javadoc claimed
 * the first was "fired by the engine just before the chat client is invoked"
 * and the second "after every model response is fully consumed" — neither
 * happened. A hook of either kind received <b>silence</b>: no error, no log
 * line, no event.
 *
 * <p>★ R502 (H2): NOT "registered in settings.json" ★ the earlier wording
 * here said a user who registered one of them <i>in settings.json</i> got
 * silence. The hooks block of {@code settings.json} registers four kinds
 * only — {@code PreToolUse}, {@code PostToolUse}, {@code UserPromptSubmit}
 * and {@code Stop} — so these two kinds cannot be configured there at all;
 * a hook of either kind has to be registered programmatically. The sentence
 * named a configuration path that does not exist.
 *
 * <h2>★ WHY THE SEAM IS HERE ★</h2>
 * <p>"Before the model is called" and "after the response is consumed" are
 * exactly the two edges of a chat client. The engine's
 * {@code QueryEngine} lives in {@code aethercode-core} and cannot depend on
 * {@code aethercode-hooks} (the dependency runs the other way), so the
 * wrapper lives in THIS module and is installed by
 * {@code AetherCodeEngine}.
 *
 * <h2>★ WHAT A REFUSAL DOES ★</h2>
 * <p>A {@link Hook.Outcome.Block} on {@code PRE_MODEL_QUERY} means
 * <b>the model is not called</b>. The stream is replaced by a single
 * {@link StreamEvent.RunEnd} carrying the hook's own reason, so the user
 * learns <i>why</i> — the same contract the tool-side pre-hook has had
 * since R415 (the reason must reach the model / the user, otherwise the
 * refusal is unactionable).
 *
 * <h2>★ WHAT THE HOOK SEES ★</h2>
 * <p>The message list is passed as a <b>role/text summary</b>
 * ({@code {"role": …, "content": …, "tools": […]}}), not the raw
 * {@link ContentBlock} tree: a hook that gates a call needs to know what
 * was said and which tools were asked for, and a summary cannot be
 * mutated into the engine's transcript by accident.
 */
public final class HookedChatClient implements ChatClient {

    private static final Logger LOG = LoggerFactory.getLogger(HookedChatClient.class);

    /** The stop reason a refused model call ends with. */
    public static final String BLOCKED_STOP_REASON = "hook_blocked";

    private final ChatClient delegate;
    private final HookRegistry registry;
    /** the session the hooks belong to. A SUPPLIER, not a
     *  constant: the engine's session changes under it
     *  ({@code loadSession}), and a hook that keeps the old
     *  session id is a hook that audits the wrong run. */
    private final java.util.function.Supplier<String> sessionId;
    /** the iteration number handed to the hook — 1-based per client. */
    private final AtomicInteger iteration = new AtomicInteger();

    public HookedChatClient(ChatClient delegate, HookRegistry registry, String sessionId) {
        this(delegate, registry, () -> sessionId == null ? "" : sessionId);
    }

    public HookedChatClient(ChatClient delegate, HookRegistry registry,
                            java.util.function.Supplier<String> sessionId) {
        this.delegate = delegate;
        this.registry = registry;
        this.sessionId = sessionId == null ? () -> "" : sessionId;
    }

    /** the client this wrapper delegates to. */
    public ChatClient delegate() {
        return delegate;
    }

    /** the session id the hooks are fired for. */
    private String sid() {
        try {
            String s = sessionId.get();
            return s == null ? "" : s;
        } catch (RuntimeException e) {
            return "";
        }
    }

    @Override
    public String modelId() {
        return delegate.modelId();
    }

    @Override
    public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
        int iter = iteration.incrementAndGet();
        Hook.Outcome pre = fire(Hook.Kind.PRE_MODEL_QUERY,
                Hook.HookContext.forPreModelQuery(sid(), modelId(), iter, summarise(messages)));
        if (pre instanceof Hook.Outcome.Block b) {
            // The model is NOT called. The reason travels on the
            // wire so the user learns which hook refused and why.
            LOG.info("PRE_MODEL_QUERY hook refused the model call: {}", b.reason());
            return Stream.of(new StreamEvent.RunEnd(
                    BLOCKED_STOP_REASON + ": " + b.reason(), List.of()));
        }
        Stream<StreamEvent> src;
        try {
            src = delegate.stream(messages, systemPrompt, tools);
        } catch (RuntimeException e) {
            // the delegate blew up before producing a stream —
            // nothing to post about.
            throw e;
        }
        return wrap(src, iter);
    }

    /**
     * Tee the delegate's stream: pass every event through
     * unchanged, accumulate the model's text and its tool calls,
     * and fire {@code POST_STREAM_END} once the response has been
     * fully consumed.
     */
    private Stream<StreamEvent> wrap(Stream<StreamEvent> src, int iter) {
        Iterator<StreamEvent> it = src.iterator();
        StringBuilder text = new StringBuilder();
        List<Map<String, Object>> toolCalls = new ArrayList<>();
        Spliterator<StreamEvent> sp = new Spliterators.AbstractSpliterator<StreamEvent>(
                Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL) {
            private boolean posted = false;

            @Override
            public boolean tryAdvance(Consumer<? super StreamEvent> action) {
                boolean has;
                try {
                    has = it.hasNext();
                } catch (RuntimeException e) {
                    post(iter, text, toolCalls);
                    throw e;
                }
                if (!has) {
                    // the response is fully consumed — this is the
                    // "after the model's response" edge.
                    post(iter, text, toolCalls);
                    return false;
                }
                StreamEvent ev = it.next();
                if (ev instanceof StreamEvent.TextDelta td) {
                    text.append(td.text());
                } else if (ev instanceof StreamEvent.ToolUseStart tu) {
                    Map<String, Object> call = new LinkedHashMap<>();
                    call.put("name", tu.name());
                    call.put("input", tu.input() == null ? Map.of() : tu.input());
                    toolCalls.add(call);
                } else if (ev instanceof StreamEvent.RunEnd) {
                    // ★ THE RESPONSE IS COMPLETE AT THE RunEnd ★ the
                    // engine stops pulling events once it sees the
                    // RunEnd, so waiting for the iterator to be
                    // exhausted would mean the hook NEVER fires. The
                    // model's response ends AT the RunEnd — that is
                    // the "after the response is fully consumed" edge.
                    post(iter, text, toolCalls);
                }
                action.accept(ev);
                return true;
            }

            private void post(int i, StringBuilder t, List<Map<String, Object>> calls) {
                if (posted) return;
                posted = true;
                try {
                    // ★ R502 (H2): THE VERDICT IS DROPPED HERE, ON PURPOSE ★
                    // POST_STREAM_END fires after the response is fully
                    // consumed — there is nothing left to refuse, so the
                    // outcome is informational and is not acted on here. A
                    // Block on this kind does NOT stop the turn, and
                    // {@link HookRegistry#canRefuse(Hook.Kind)} says the same
                    // thing: the two must not tell different stories.
                    fire(Hook.Kind.POST_STREAM_END, Hook.HookContext.forPostStreamEnd(
                            sid(), modelId(), i, t.toString(), calls));
                } catch (RuntimeException e) {
                    LOG.warn("POST_STREAM_END hook failed: {}", e.getMessage());
                }
            }
        };
        return StreamSupport.stream(sp, false);
    }

    /** run one kind of hook; a broken chain must not break the model call. */
    private Hook.Outcome fire(Hook.Kind kind, Hook.HookContext ctx) {
        if (registry == null) return new Hook.Outcome.Continue();
        try {
            Hook.Outcome o = registry.runAll(kind, ctx).join();
            return o == null ? new Hook.Outcome.Continue() : o;
        } catch (Exception e) {
            // ★ THE CHAIN ITSELF COULD NOT BE CONSULTED ★ the
            // registry already turns a hook that threw or overran
            // into a Block (fail-closed). This is the net for a
            // BRIDGE-level failure.
            LOG.warn("hook chain ({}) could not be consulted: {}", kind, e.getMessage());
            // ★ R502 (H3): THE BRIDGE READS THE SAME TABLE ★ ★ THIS
            // USED TO BE FAIL-OPEN, ALWAYS ★ the comment below said
            // "the model call is not a destructive action a guardrail
            // must refuse" — but {@code PRE_MODEL_QUERY} gates the
            // model call exactly the way {@code USER_PROMPT_SUBMIT}
            // gates the prompt, and the bridge already refused it
            // when the chain answered Block. So the chain failing
            // was the ONE path where the guardrail silently did
            // not apply: the model was called, the turn looked
            // normal, and the only trace was a log line. Now the
            // bridge asks {@link HookRegistry#canRefuse(Hook.Kind)}
            // — the same table the registry's own failure path
            // reads — so there is one reading of "which kinds can
            // be refused" and the bridge cannot drift from it.
            if (registry.failClosed() && HookRegistry.canRefuse(kind)) {
                return new Hook.Outcome.Block(
                        "hook chain (" + kind + ") could not be consulted: " + e.getMessage()
                                + " — the call is refused (fail-closed). Fix the hook, or set "
                                + "\"failClosed\": false in the hooks block of settings.json "
                                + "to allow it.");
            }
            // ★ AND THE KINDS WITH NOTHING TO REFUSE ★ a post hook
            // (or any kind the table does not list) keeps the old
            // behaviour: the chain's failure is logged and the call
            // proceeds — there is no action to refuse.
            return new Hook.Outcome.Continue();
        }
    }

    /**
     * The message list as a role/text summary.
     *
     * @see Hook.HookContext#forPreModelQuery
     */
    static List<Map<String, Object>> summarise(List<Message> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (messages == null) return out;
        for (Message m : messages) {
            if (m == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("role", m.role() == null ? "" : m.role().name());
            StringBuilder body = new StringBuilder();
            List<String> tools = new ArrayList<>();
            if (m.content() != null) {
                for (ContentBlock b : m.content()) {
                    if (b instanceof ContentBlock.TextBlock tb) {
                        if (body.length() > 0) body.append('\n');
                        body.append(tb.text());
                    } else if (b instanceof ContentBlock.ToolUseBlock tub) {
                        tools.add(tub.name());
                    }
                }
            }
            row.put("content", body.toString());
            if (!tools.isEmpty()) row.put("tools", tools);
            out.add(row);
        }
        return out;
    }
}
