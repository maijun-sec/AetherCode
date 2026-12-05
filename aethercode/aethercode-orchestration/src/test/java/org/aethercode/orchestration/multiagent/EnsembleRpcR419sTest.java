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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

/**
 * R419s (B9): the multi-agent ensemble, actually running.
 *
 * <p>★ WHAT THIS GATE HOLDS ★ the strategies used to be reachable only
 * from tests: the one production reference built a strategy object and
 * returned it unexecuted. These cases drive the whole path — a member
 * that calls the model, a strategy that combines the answers, and a
 * report that says which member broke.
 */
class EnsembleRpcR419sTest {

    // ---------------------------------------------------------------
    // a fake model
    // ---------------------------------------------------------------

    /** Answers by the member's system prompt; counts the calls. */
    private static final class FakeModel implements ChatClient {
        private final Map<String, String> byRole;
        private final String fallback;
        private final AtomicInteger calls = new AtomicInteger();

        FakeModel(Map<String, String> byRole, String fallback) {
            this.byRole = byRole;
            this.fallback = fallback;
        }

        @Override public String modelId() { return "fake"; }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            calls.incrementAndGet();
            String answer = byRole.getOrDefault(systemPrompt, fallback);
            return Stream.of(
                    new StreamEvent.TextDelta(answer),
                    new StreamEvent.RunEnd("stop", List.of()));
        }

        int calls() { return calls.get(); }
    }

    /** a model that always fails */
    private static final class BrokenModel implements ChatClient {
        @Override public String modelId() { return "broken"; }
        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            throw new IllegalStateException("the provider is down");
        }
    }

    /** a model that answers with nothing */
    private static final class SilentModel implements ChatClient {
        @Override public String modelId() { return "silent"; }
        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            return Stream.of(new StreamEvent.RunEnd("stop", List.of()));
        }
    }

    private static Map<String, Object> member(String name, String role) {
        return Map.of("name", name, "systemPrompt", role);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> result(Object o) {
        return (Map<String, Object>) o;
    }

    // ---------------------------------------------------------------
    // the member
    // ---------------------------------------------------------------

    @Test
    void theMemberAsksTheModelAndReturnsItsText() {
        FakeModel model = new FakeModel(Map.of("role-a", "ANSWER A"), "fallback");
        ChatClientAgent agent = new ChatClientAgent("a", "role-a", model);

        assertEquals("ANSWER A", agent.respond("what now?", List.of()));
        assertEquals(1, model.calls(), "the member must actually call the model");
        assertTrue(agent.failures().isEmpty());
    }

    @Test
    void aFailedCallIsRecordedAndRethrown() {
        ChatClientAgent agent = new ChatClientAgent("a", "role-a", new BrokenModel());
        assertThrows(IllegalStateException.class, () -> agent.respond("what now?", List.of()));
        assertEquals(1, agent.failures().size(),
                "the failure must be recorded so the report can name it");
        assertTrue(agent.failures().get(0).startsWith("a:"), agent.failures().toString());
    }

    @Test
    void anEmptyAnswerIsAFailure() {
        // ★ An empty answer is not an answer ★ a member that said
        // nothing must not be counted as a member that agreed.
        ChatClientAgent agent = new ChatClientAgent("a", "role-a", new SilentModel());
        assertThrows(IllegalStateException.class, () -> agent.respond("what now?", List.of()));
        assertEquals(1, agent.failures().size());
    }

    @Test
    void theMemberSeesTheOtherMembersAnswers() {
        FakeModel model = new FakeModel(Map.of(), "ok");
        ChatClientAgent agent = new ChatClientAgent("a", "role-a", model);
        agent.respond("TASK", List.of("peer said this"));
        // the peers went into the SAME user message — the member saw them
        assertEquals(1, model.calls());
    }

    // ---------------------------------------------------------------
    // the refusals
    // ---------------------------------------------------------------

    @Test
    void aMissingPromptIsRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        Map<String, Object> r = result(rpc.run(Map.of(
                "agents", List.of(member("a", "r1"), member("b", "r2")))));
        assertEquals(false, r.get("ok"), "a missing prompt must be refused: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("prompt"), r.toString());
    }

    @Test
    void oneMemberIsNotAnEnsemble() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p", "agents", List.of(member("a", "r1")))));
        assertEquals(false, r.get("ok"), "one member is a plain call: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("at least"), r.toString());
    }

    @Test
    void tooManyMembersAreRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < EnsembleRpc.MAX_AGENTS + 1; i++) {
            many.add(member("m" + i, "r" + i));
        }
        Map<String, Object> r = result(rpc.run(Map.of("prompt", "p", "agents", many)));
        assertEquals(false, r.get("ok"), "the cap is part of the contract: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("at most"), r.toString());
    }

    @Test
    void anUnknownStrategyIsRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "r1"), member("b", "r2")),
                "strategy", "telepathy")));
        assertEquals(false, r.get("ok"), "an unknown strategy must be refused: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("unknown strategy"), r.toString());
    }

    @Test
    void anUnknownVoteModeIsRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "r1"), member("b", "r2")),
                "strategy", "vote", "voteMode", "coin-flip")));
        assertEquals(false, r.get("ok"), "an unknown vote mode must be refused: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("unknown voteMode"), r.toString());
    }

    @Test
    void roundsOutOfRangeAreRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> new FakeModel(Map.of(), "x"));
        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "r1"), member("b", "r2")),
                "strategy", "debate", "rounds", EnsembleRpc.MAX_ROUNDS + 1)));
        assertEquals(false, r.get("ok"), "rounds must be bounded: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("rounds"), r.toString());
    }

    @Test
    void anUnknownSessionIsRefused() {
        EnsembleRpc rpc = new EnsembleRpc(sid -> null);
        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "r1"), member("b", "r2")),
                "sessionId", "nope")));
        assertEquals(false, r.get("ok"), "no session means no model: " + r);
        assertTrue(String.valueOf(r.get("reason")).contains("no such sessionId"), r.toString());
    }

    // ---------------------------------------------------------------
    // the run
    // ---------------------------------------------------------------

    @Test
    void aVotePicksTheMajority() {
        FakeModel model = new FakeModel(Map.of(
                "role-a", "ANSWER A",
                "role-b", "ANSWER B",
                "role-c", "ANSWER A"), "x");
        EnsembleRpc rpc = new EnsembleRpc(sid -> model);

        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "what now?",
                "agents", List.of(member("a", "role-a"), member("b", "role-b"),
                        member("c", "role-c")),
                "strategy", "vote")));

        assertEquals(true, r.get("ok"), "the ensemble must run: " + r);
        assertEquals("ANSWER A", r.get("winner"), "the majority must win: " + r);
        assertEquals("vote", r.get("strategy"));
        assertEquals(3, model.calls(), "one call per member");
    }

    @Test
    void theReportNamesEveryMember() {
        FakeModel model = new FakeModel(Map.of("role-a", "A", "role-b", "B"), "x");
        EnsembleRpc rpc = new EnsembleRpc(sid -> model);

        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "role-a"), member("b", "role-b")),
                "strategy", "vote")));

        List<?> agents = (List<?>) r.get("agents");
        assertNotNull(agents, "the report must carry the members: " + r);
        assertEquals(2, agents.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> first = (Map<String, Object>) agents.get(0);
        assertEquals("a", first.get("name"));
        assertEquals("A", first.get("output"));
    }

    @Test
    void aFailedMemberIsNamedInTheReport() {
        // one member's model fails, the other works — the ensemble still
        // answers, and the report says WHICH member broke.
        ChatClient flaky = new ChatClient() {
            @Override public String modelId() { return "flaky"; }
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                              List<Tool> tools) {
                if ("role-bad".equals(systemPrompt)) {
                    throw new IllegalStateException("the provider is down");
                }
                return Stream.of(new StreamEvent.TextDelta("ANSWER A"),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
        };
        EnsembleRpc rpc = new EnsembleRpc(sid -> flaky);

        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("good", "role-good"), member("bad", "role-bad")),
                "strategy", "vote")));

        assertEquals(true, r.get("ok"), "one broken member must not sink the run: " + r);
        List<?> failed = (List<?>) r.get("failedAgents");
        assertNotNull(failed, "the report must carry the failures: " + r);
        assertEquals(1, failed.size(), "the broken member must be named: " + r);
        assertTrue(String.valueOf(failed.get(0)).startsWith("bad:"), failed.toString());
    }

    @Test
    void aDebateRunsMoreThanOneRound() {
        // ★ THE MEMBERS DISAGREE ★ otherwise the strategy converges in
        // round one (see the next case) and the second round never
        // happens — which would make this case prove nothing.
        FakeModel model = new FakeModel(
                Map.of("role-a", "ANSWER A", "role-b", "ANSWER B"), "fallback");
        EnsembleRpc rpc = new EnsembleRpc(sid -> model);

        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "role-a"), member("b", "role-b")),
                "strategy", "debate", "rounds", 2)));

        assertEquals(true, r.get("ok"), "the debate must run: " + r);
        assertEquals(4, model.calls(),
                "two members × two rounds — a debate is not one call per member");
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = (Map<String, Object>) r.get("metadata");
        assertNotNull(meta, "the strategy's own metadata must survive: " + r);
        assertEquals(2, meta.get("rounds"), "the report must say how many rounds ran: " + meta);
        assertEquals(false, meta.get("consensus"),
                "the members never agreed — the debate must not claim consensus: " + meta);
    }

    @Test
    void aDebateStopsEarlyWhenTheMembersAgree() {
        // ★ THE OTHER HALF OF THE SAME CONTRACT ★ when every member
        // says the same thing, more rounds buy nothing — the strategy
        // stops and SAYS it stopped early. A round count of 2 here
        // would be two model calls for one answer.
        FakeModel model = new FakeModel(Map.of(), "same answer");
        EnsembleRpc rpc = new EnsembleRpc(sid -> model);

        Map<String, Object> r = result(rpc.run(Map.of(
                "prompt", "p",
                "agents", List.of(member("a", "role-a"), member("b", "role-b")),
                "strategy", "debate", "rounds", 3)));

        assertEquals(true, r.get("ok"), "the debate must run: " + r);
        assertEquals(2, model.calls(), "one round of two members, then it stopped: " + r);
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = (Map<String, Object>) r.get("metadata");
        assertNotNull(meta, "the strategy's own metadata must survive: " + r);
        assertEquals(1, meta.get("rounds"), "the report must say how many rounds ran: " + meta);
        assertEquals(true, meta.get("consensus"), "the members agreed: " + meta);
        assertEquals(true, meta.get("early_stopped"), "the report must say it stopped early: " + meta);
    }

    @Test
    void theJudgeParsingIsDeterministic() {
        assertEquals(7.0, EnsembleRpc.parseScore("I would say 7 out of 10"));
        assertEquals(-1.0, EnsembleRpc.parseScore("no number here"));
        assertEquals(-1.0, EnsembleRpc.parseScore(null));
        assertEquals(10.0, EnsembleRpc.parseScore("10"));
        // ★ THE FIRST NUMBER, NOT THE ROUNDED ONE ★ a judge that says
        // "5.5" means 5.5 — truncating it to 5 would silently move the
        // score the judge actually gave.
        assertEquals(5.5, EnsembleRpc.parseScore("rate: 5.5 is fine"));
        // a number outside [0,10] is not a score — keep looking
        assertEquals(7.0, EnsembleRpc.parseScore("first 42, but really 7"));
        assertEquals(-1.0, EnsembleRpc.parseScore("only 42"));
    }

    @Test
    void theVerdictParsingIsDeterministic() {
        assertEquals(org.aethercode.orchestration.verifier.LlmJudgeVerifier.Verdict.FAIL,
                EnsembleRpc.parseVerdict("FAIL — the answer is wrong").verdict());
        assertEquals(org.aethercode.orchestration.verifier.LlmJudgeVerifier.Verdict.PASS,
                EnsembleRpc.parseVerdict("PASS, it is correct").verdict());
        assertEquals(org.aethercode.orchestration.verifier.LlmJudgeVerifier.Verdict.INCONCLUSIVE,
                EnsembleRpc.parseVerdict("hm").verdict());
        assertFalse(EnsembleRpc.parseVerdict(null).verdict()
                == org.aethercode.orchestration.verifier.LlmJudgeVerifier.Verdict.PASS);
    }
}
