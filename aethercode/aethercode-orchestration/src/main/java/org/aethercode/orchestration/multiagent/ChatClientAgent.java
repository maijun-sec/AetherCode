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

package org.aethercode.orchestration.multiagent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;

/**
 * R419s (B9): an ensemble member that is a REAL model call.
 *
 * <p>★ WHY THIS CLASS IS THE POINT ★ The multi-agent machinery was
 * complete and reachable only in tests: {@code MultiAgentOrchestrator}
 * and its five strategies ran against stub {@link AgentFn}s, and the
 * one production reference — {@code AgentArchitectureSelector.buildStrategy}
 * — built a strategy object and <b>returned it unexecuted</b>. An
 * {@code AgentFn} that talks to a model is what turns "a strategy
 * object" into "a strategy that ran".
 *
 * <p>★ WHAT AN AGENT IS ★ a name, a system prompt, and the session's
 * chat client. The ensemble varies the <b>role</b> (the system prompt),
 * not the model — the daemon has one provider configuration per
 * session, and pretending otherwise would be a claim the wire cannot
 * back.
 *
 * <p>★ THE AGENT NEVER SWALLOWS ITS OWN FAILURE ★ A failed agent
 * throws: the strategies contain it (they substitute a sentinel and
 * keep going), and this agent records the failure in
 * {@link #failures()} so the caller can say <b>which</b> member broke
 * instead of returning a confident answer built on half the ensemble.
 */
public final class ChatClientAgent implements AgentFn<String> {

    private final String name;
    private final String systemPrompt;
    private final ChatClient chatClient;

    /**
     * The failures this agent hit.
     *
     * <p>★ PER-RUN, NOT PER-PROCESS ★ the daemon creates fresh agent
     * instances for every ensemble run, so this list is exactly "what
     * went wrong in THIS run" — no cross-run leakage.
     */
    private final List<String> failures = new CopyOnWriteArrayList<>();

    /**
     * @param name the agent's stable name (the audit trail's handle)
     * @param systemPrompt the role's prompt; blank means "no extra role"
     * @param chatClient the client to call
     */
    public ChatClientAgent(String name, String systemPrompt, ChatClient chatClient) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must be non-blank");
        Objects.requireNonNull(chatClient, "chatClient");
        this.name = name;
        this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
        this.chatClient = chatClient;
    }

    @Override
    public String name() {
        return name;
    }

    /** The failures this agent hit in this run (empty when it worked). */
    public List<String> failures() {
        return List.copyOf(failures);
    }

    @Override
    public String respond(String prompt, List<String> peers) {
        String user = buildUserPrompt(prompt, peers);
        try {
            return callOnce(chatClient, systemPrompt, user);
        } catch (RuntimeException e) {
            failures.add(name + ": " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            throw e;
        }
    }

    /**
     * ★ ONE WAY TO CALL THE MODEL IN THIS PACKAGE ★
     *
     * <p>★ WHY IT IS SHARED ★ the ensemble member and the judge (the
     * critic / verifier that scores the members) both need "ask the
     * model, get the text". Two copies of that loop are two copies of
     * the error handling — and the error handling is the part that
     * decides whether a failed call is reported or swallowed.
     *
     * @param chatClient the client to call
     * @param systemPrompt the role's system prompt
     * @param userPrompt the user message
     * @return the model's text (never blank)
     * @throws RuntimeException when the call fails or the model says
     *         nothing — an empty answer is not an answer
     */
    static String callOnce(ChatClient chatClient, String systemPrompt, String userPrompt) {
        String out;
        try (Stream<StreamEvent> stream = chatClient.stream(
                List.of(Message.userText(userPrompt == null ? "" : userPrompt)),
                systemPrompt == null ? "" : systemPrompt, List.of())) {
            StringBuilder sb = new StringBuilder();
            for (Iterator<StreamEvent> it = stream.iterator(); it.hasNext(); ) {
                StreamEvent ev = it.next();
                if (ev instanceof StreamEvent.TextDelta td) {
                    sb.append(td.text());
                } else if (ev instanceof StreamEvent.RunEnd re) {
                    // ★ THE STOP REASON IS A FACT ABOUT THE ANSWER ★ a
                    // run that ended in an error produced no trustworthy
                    // answer, even if some text arrived before the
                    // failure.
                    if (re.isErrorOutcome()) {
                        throw new IllegalStateException(
                                "the model call ended in a failure: " + re.stopReason());
                    }
                    break;
                }
            }
            out = sb.toString().strip();
        }
        if (out.isEmpty()) {
            // ★ AN EMPTY ANSWER IS NOT AN ANSWER ★ a member that said
            // nothing must not be counted as a member that agreed.
            throw new IllegalStateException("the model returned no text");
        }
        return out;
    }

    /**
     * The user message this agent sends.
     *
     * <p>★ THE PEERS ARE THE OTHER MEMBERS' ANSWERS ★ the debate
     * strategy passes them; the vote and independent strategies pass
     * nothing. They are labelled, so a member can tell "the other
     * agents said" from "the task".
     */
    private static String buildUserPrompt(String prompt, List<String> peers) {
        StringBuilder sb = new StringBuilder(prompt == null ? "" : prompt);
        if (peers != null && !peers.isEmpty()) {
            sb.append("\n\nOther members of this ensemble said:\n");
            int i = 1;
            for (String p : peers) {
                sb.append("--- member ").append(i++).append(" ---\n");
                sb.append(p == null ? "" : p).append('\n');
            }
            sb.append("\nGive your own answer. Say what you think, not what you agree with.");
        }
        return sb.toString();
    }

    /** the agents' names, in order — for the RPC's echo of the spec. */
    public static List<String> namesOf(List<? extends AgentFn<String>> agents) {
        List<String> out = new ArrayList<>();
        for (AgentFn<String> a : agents) out.add(a.name());
        return out;
    }
}
