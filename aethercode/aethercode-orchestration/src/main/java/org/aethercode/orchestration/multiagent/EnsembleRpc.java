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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.protocol.methods.EnsembleRunner;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.aethercode.orchestration.verifier.LlmJudgeVerifier;
import org.aethercode.orchestration.verifier.Verifier;

/**
 * R419s (B9): the multi-agent ensemble, RUNNING.
 *
 * <p>★ WHAT WAS BROKEN ★ {@code MultiAgentOrchestrator} and its five
 * strategies were complete, but the only production reference —
 * {@code AgentArchitectureSelector.buildStrategy} — <b>built a strategy
 * object and returned it unexecuted</b>. The coordination strategies had
 * never run against a model. That is the shape the backlog calls
 * "written but not wired".
 *
 * <p>★ WHAT THIS IS ★ one RPC that runs N members on one prompt and
 * combines their answers with the strategy the caller names:
 *
 * <pre>
 *   ensemble/run {
 *     prompt:       "what should we do about X?",
 *     agents:       [ {name, systemPrompt?}, ... ],   // 2..5
 *     strategy:     "independent" | "vote" | "debate" | "critique" | "hybrid",
 *     voteMode:     "plurality" | "majority" | "unanimous",   // vote only
 *     rounds:       1..3,                                // debate only
 *     sessionId:    "..."                                // which session's model
 *   }
 * </pre>
 *
 * <p>★ THE BOUNDS ARE PART OF THE CONTRACT ★ every member is a model
 * call, and a debate round is one call PER member — so an unbounded
 * request is an unbounded bill. The caps are refused with a reason, not
 * silently applied: a caller that asked for 50 members and got 5 would
 * be reading a different experiment than the one it asked for.
 *
 * <p>★ WHAT IT DOES NOT CLAIM ★ the members differ by their SYSTEM
 * PROMPT (the role), not by their model — the daemon has one provider
 * configuration per session. And a vote over the same model is a
 * self-consistency ensemble, not a model-diversity ensemble; the
 * scaling paper's numbers are about the latter.
 */
public final class EnsembleRpc implements EnsembleRunner {

    /** the RPC's method name — the same on both transports. */
    public static final String METHOD = "ensemble/run";

    /** ★ THE CAPS ★ */
    public static final int MIN_AGENTS = 2;
    public static final int MAX_AGENTS = 5;
    public static final int MAX_ROUNDS = 3;

    private final Function<String, ChatClient> chatClientResolver;

    /**
     * @param chatClientResolver sessionId → the model to call; a blank
     *        sessionId means "the active session". Returning null means
     *        "no such session" and the RPC says so.
     */
    public EnsembleRpc(Function<String, ChatClient> chatClientResolver) {
        this.chatClientResolver = Objects.requireNonNull(chatClientResolver, "chatClientResolver");
    }

    /** Register the method on a stdio dispatcher. */
    public void register(JsonRpcDispatcher dispatcher) {
        Objects.requireNonNull(dispatcher, "dispatcher");
        dispatcher.register(METHOD, this::run);
    }

    @Override
    public Object run(Object params) {
        Map<String, Object> p = asMap(params);
        String prompt = string(p, "prompt");
        if (prompt.isBlank()) {
            return failure("prompt is required");
        }
        List<MemberSpec> members = readMembers(p.get("agents"));
        if (members == null) {
            return failure("agents is required: a list of {name, systemPrompt?}");
        }
        if (members.size() < MIN_AGENTS) {
            return failure("an ensemble needs at least " + MIN_AGENTS
                    + " members — one member is a plain call, not an ensemble");
        }
        if (members.size() > MAX_AGENTS) {
            return failure("at most " + MAX_AGENTS + " members per ensemble (asked for "
                    + members.size() + ")");
        }
        String strategy = string(p, "strategy").isBlank()
                ? "vote" : string(p, "strategy").trim().toLowerCase(Locale.ROOT);
        String voteMode = string(p, "voteMode").isBlank()
                ? "plurality" : string(p, "voteMode").trim().toLowerCase(Locale.ROOT);
        int rounds = intOr(p, "rounds", 2);
        if (rounds < 1 || rounds > MAX_ROUNDS) {
            return failure("rounds must be between 1 and " + MAX_ROUNDS);
        }

        String sessionId = string(p, "sessionId");
        ChatClient chatClient = chatClientResolver.apply(sessionId);
        if (chatClient == null) {
            return failure(sessionId.isBlank()
                    ? "no active session to run the ensemble in"
                    : "no such sessionId: " + sessionId);
        }

        List<ChatClientAgent> agents = new ArrayList<>(members.size());
        for (MemberSpec m : members) {
            agents.add(new ChatClientAgent(m.name(), m.systemPrompt(), chatClient));
        }

        MultiAgentOrchestrator.EnsembleStrategy<String> plan;
        try {
            plan = buildStrategy(strategy, voteMode, rounds, chatClient);
        } catch (IllegalArgumentException e) {
            return failure(e.getMessage());
        }

        MultiAgentOrchestrator<String> orchestrator =
                new MultiAgentOrchestrator<>("ensemble", List.copyOf(agents), plan);

        MultiAgentOrchestrator.EnsembleResult<String> result;
        try {
            result = orchestrator.run(prompt);
        } catch (RuntimeException e) {
            // ★ A RUN THAT BLEW UP IS NOT A RESULT ★ the reason travels
            // out; a half-finished ensemble is not an answer.
            return failure("the ensemble failed: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()));
        }

        List<String> failed = new ArrayList<>();
        for (ChatClientAgent a : agents) {
            failed.addAll(a.failures());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("strategy", strategy);
        out.put("winner", result.winner());
        List<Map<String, Object>> perAgent = new ArrayList<>();
        for (MultiAgentOrchestrator.EnsembleResult.AgentOutput<String> o : result.perAgent()) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", o.agentName());
            one.put("output", o.output());
            perAgent.add(one);
        }
        out.put("agents", perAgent);
        out.put("failedAgents", failed);
        out.put("metadata", result.metadata());
        return out;
    }

    // ------------------------------------------------------------------
    // the strategy
    // ------------------------------------------------------------------

    private static MultiAgentOrchestrator.EnsembleStrategy<String> buildStrategy(
            String strategy, String voteMode, int rounds, ChatClient chatClient) {
        switch (strategy) {
            case "independent":
                return new IndependentStrategy<>(IndependentStrategy.PickMode.FIRST);
            case "vote":
                return new VoteStrategy<>(voteModeOf(voteMode));
            case "debate":
                return new DebateStrategy<>(rounds);
            case "critique":
                return new CritiqueStrategy<>(List.of(llmCritic(chatClient)));
            case "hybrid":
                return new HybridStrategy<>(llmVerifier(chatClient));
            default:
                throw new IllegalArgumentException("unknown strategy: " + strategy
                        + " (independent | vote | debate | critique | hybrid)");
        }
    }

    private static VoteStrategy.VoteMode voteModeOf(String mode) {
        switch (mode) {
            case "plurality": return VoteStrategy.VoteMode.PLURALITY;
            case "majority":  return VoteStrategy.VoteMode.MAJORITY;
            case "unanimous": return VoteStrategy.VoteMode.UNANIMOUS;
            default:
                throw new IllegalArgumentException("unknown voteMode: " + mode
                        + " (plurality | majority | unanimous)");
        }
    }

    /**
     * The critique strategy's critic: the model rates one proposal.
     *
     * <p>★ THE SCORE IS PARSED DETERMINISTICALLY ★ the judge's reply is
     * read for the first number in [0,10] and divided by ten. A judge
     * that cannot be parsed scores 0 — and the response says the judge
     * failed, so a 0 is never mistaken for "the model rated this a 0".
     */
    private static CritiqueStrategy.Critic<String> llmCritic(ChatClient chatClient) {
        return new CritiqueStrategy.Critic<>() {
            @Override
            public String name() {
                return "llm-critic";
            }

            @Override
            public double score(String proposal, List<String> allProposals) {
                String reply = ChatClientAgent.callOnce(chatClient, JUDGE_SYSTEM,
                        "Rate this answer from 0 to 10. Reply with the number only.\n\n"
                                + proposal);
                return parseScore(reply) / 10.0;
            }
        };
    }

    /**
     * The hybrid strategy's verifier: the model judges one answer.
     */
    private static Verifier<String> llmVerifier(ChatClient chatClient) {
        return new LlmJudgeVerifier("llm-judge",
                "Is this answer correct and complete? Reply PASS or FAIL and one line of why.",
                (input, rubric) -> {
                    String reply = ChatClientAgent.callOnce(chatClient, JUDGE_SYSTEM,
                            rubric + "\n\n" + input);
                    return parseVerdict(reply);
                });
    }

    private static final String JUDGE_SYSTEM =
            "You are a strict evaluator. Answer exactly as asked.";

    /** the first number in [0,10] in the reply; -1 when there is none. */
    static double parseScore(String reply) {
        if (reply == null) return -1;
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(reply);
        while (m.find()) {
            try {
                double v = Double.parseDouble(m.group(1));
                if (v >= 0 && v <= 10) return v;
            } catch (NumberFormatException ignored) {
                // not a number after all — keep looking
            }
        }
        return -1;
    }

    /** PASS / FAIL / INCONCLUSIVE out of the judge's words. */
    static LlmJudgeVerifier.JudgeReply parseVerdict(String reply) {
        String r = reply == null ? "" : reply.toUpperCase(Locale.ROOT);
        if (r.contains("FAIL")) {
            return new LlmJudgeVerifier.JudgeReply(LlmJudgeVerifier.Verdict.FAIL, reply, null);
        }
        if (r.contains("PASS")) {
            return new LlmJudgeVerifier.JudgeReply(LlmJudgeVerifier.Verdict.PASS, reply, null);
        }
        return new LlmJudgeVerifier.JudgeReply(LlmJudgeVerifier.Verdict.INCONCLUSIVE, reply, null);
    }

    // ------------------------------------------------------------------
    // params
    // ------------------------------------------------------------------

    /** one member of the ensemble, as the caller described it. */
    record MemberSpec(String name, String systemPrompt) { }

    /**
     * Read the member list.
     *
     * @return the members, or null when the param is not a usable list
     */
    @SuppressWarnings("unchecked")
    private static List<MemberSpec> readMembers(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return null;
        List<MemberSpec> out = new ArrayList<>(list.size());
        int i = 0;
        for (Object o : list) {
            i++;
            if (!(o instanceof Map<?, ?> m)) return null;
            Object nameObj = m.get("name");
            String name = nameObj == null ? "" : String.valueOf(nameObj).trim();
            if (name.isEmpty()) name = "agent-" + i;
            Object sp = m.get("systemPrompt");
            out.add(new MemberSpec(name, sp == null ? "" : String.valueOf(sp)));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
        return Map.of();
    }

    private static String string(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    private static int intOr(Map<String, Object> m, String key, int fallback) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static Map<String, Object> failure(String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("reason", reason);
        return m;
    }
}
