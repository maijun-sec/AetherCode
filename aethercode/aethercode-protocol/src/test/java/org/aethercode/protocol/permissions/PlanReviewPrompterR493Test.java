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

package org.aethercode.protocol.permissions;

import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R493: the plan review publishes the PLAN's answers, and a rejection
 * tells the model what to do next.
 *
 * <p>★ THE TWO HALVES ★ the daemon owns which answers exist (the plan
 * publishes three, not the consent matrix's ten), and the model reads
 * the rejection (which has to say "ask the user, then write a new
 * plan" -- the generic wording leaves the model with a refusal and no
 * next step).
 */
class PlanReviewPrompterR493Test {

    private static Tool planTool() {
        return new Tool() {
            @Override public String name() { return "todo_write"; }
            @Override public String description() { return "plan"; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public boolean isPlanProposal(Map<String, Object> input) {
                Object todos = input == null ? null : input.get("todos");
                return todos instanceof List<?> list && !list.isEmpty();
            }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<Tool.ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
            }
        };
    }

    private static Map<String, Object> plan() {
        return Map.of("todos", List.of(Map.of("content", "write the parser", "status", "pending")));
    }

    private static final class StubMethods extends AetherCodeMethods {
        private final List<JsonRpcNotification> out;
        StubMethods(AetherCodeEngine engine, List<JsonRpcNotification> sink) {
            super(engine, sink::add);
            this.out = sink;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> firstParams() {
            return (Map<String, Object>) out.get(0).params();
        }
        String firstRequestId() {
            return String.valueOf(firstParams().get("requestId"));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> optionList(Map<String, Object> payload) {
        Object v = payload.get("options");
        assertThat(v).as("the ask must publish the answers").isNotNull();
        return (List<Map<String, Object>>) v;
    }

    @Test
    void aPlanProposal_publishesThePlansOwnAnswers(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(planTool(), plan(), "Review Plan: the model is proposing a plan.");

        List<Map<String, Object>> options = optionList(methods.firstParams());
        assertThat(options)
                .as("a plan review publishes the plan's three answers, not the consent matrix")
                .hasSize(3);
        assertThat(options.get(0))
                .containsEntry("index", 1)
                .containsEntry("kind", "once")
                .containsEntry("decision", "allow");
        assertThat(options.get(1))
                .as("the second answer remembers for the session")
                .containsEntry("index", 2)
                .containsEntry("kind", "standard")
                .containsEntry("decision", "allow")
                .containsEntry("scope", "session");
        assertThat(options.get(2))
                .containsEntry("index", 3)
                .containsEntry("kind", "once")
                .containsEntry("decision", "deny");
    }

    @Test
    void anOrdinaryCall_stillPublishesTheConsentMatrix(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        prompter.ask(new Tool() {
            @Override public String name() { return "bash"; }
            @Override public String description() { return "bash"; }
            @Override public Map<String, Object> inputSchema() { return Map.of(); }
            @Override public CompletableFuture<PermissionResult> checkPermissions(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
            }
            @Override public CompletableFuture<Tool.ToolResult> call(
                    Map<String, Object> input, CallContext ctx) {
                return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
            }
        }, Map.of("command", "ls"), "really?");

        List<Map<String, Object>> options = optionList(methods.firstParams());
        assertThat(options)
                .as("an ordinary call keeps the consent matrix (8 answers, plus the")
                .as("wildcard pair when the call is categorised)")
                .hasSizeGreaterThanOrEqualTo(8);
        assertThat(options.get(0))
                .as("the first answer must be the consent matrix's own, not the plan's")
                .containsEntry("label", "Allow (this once)")
                .containsEntry("decision", "allow");
    }

    @Test
    void aRejectedPlan_tellsTheModelToWriteANewOne(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        CompletableFuture<PermissionResult> fut =
                prompter.ask(planTool(), plan(), "Review Plan: the model is proposing a plan.");

        methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "optionIndex", 3,
                "comment", "start with the reader"));

        PermissionResult verdict = fut.join();
        assertThat(verdict).isInstanceOf(PermissionResult.Deny.class);
        assertThat(((PermissionResult.Deny) verdict).message())
                .contains("The user rejected the plan")
                .contains("The user said: start with the reader")
                .contains("create a new and improved plan");
    }

    @Test
    void anApprovedPlan_isAllowed(@TempDir Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder().cwd(cwd).tools(List.<Tool>of()).build();
        StubMethods methods = new StubMethods(engine, new ArrayList<>());
        JsonRpcPermissionPrompter prompter = new JsonRpcPermissionPrompter(methods, 60_000L);

        CompletableFuture<PermissionResult> fut =
                prompter.ask(planTool(), plan(), "Review Plan: the model is proposing a plan.");

        methods.permissionResponse(Map.of(
                "requestId", methods.firstRequestId(),
                "optionIndex", 1));

        assertThat(fut.join()).isInstanceOf(PermissionResult.Allow.class);
    }
}
