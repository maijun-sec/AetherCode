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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Auto-memory extraction. Modelled after the TS
 * {@code services/extractMemories/extractMemories.ts} + the session-memory background
 * subagent. After enough messages accumulate, this class asks a model to
 * summarise the conversation and writes that summary to the session's
 * summary file, where the engine reads it back on the next turn.
 *
 * <ol>
 *   <li>Decide whether the transcript has crossed a threshold
 *       ({@link #shouldExtract})</li>
 *   <li>Ask a model for a digest of the conversation — the digest is
 *       returned as TEXT</li>
 *   <li>Write that text to
 *       {@code <summaryRoot>/<sessionId>/SESSION_SUMMARY.md}</li>
 * </ol>
 *
 * <p>★ R473 — WHAT CHANGED, AND WHY ★ three defects were in this
 * class, and each one was invisible from the outside:
 * <ol>
 *   <li><b>The file's content was the model's prose, not the
 *       summary.</b> The subagent was given a sandboxed {@code file_edit}
 *       tool and asked to write the summary into the file; the parent then
 *       ran {@code Files.writeString(memoryFile, summary)} with the text the
 *       model had emitted — overwriting the file with whatever the model
 *       had last said ("done"). The summary was gone; the file held a
 *       sentence. Now the model returns the digest and the parent writes
 *       it, so there is exactly one writer and one content.</li>
 *   <li><b>The file had no session identity.</b> It lived in
 *       {@code agent-session-memory/<agentType>}, so every session of that
 *       agent wrote to the same path and each one overwrote the last. It is
 *       now keyed by session id ({@link MemoryPaths#sessionSummaryFile}).</li>
 *   <li><b>Nothing read it back.</b> The engine skipped the SESSION scope
 *       on the recall path (the session scope's authoritative store is the
 *       daemon's SQLite), so the digest was written and never used. The
 *       engine now reads it (see the SDK's session-summary section).</li>
 * </ol>
 *
 * <p>Trigger thresholds (matching the TS sessionMemoryUtils):
 * <ul>
 *   <li>{@code minimumMessageTokensToInit = 10 000}</li>
 *   <li>{@code minimumTokensBetweenUpdate = 5 000}</li>
 *   <li>{@code toolCallsBetweenUpdates = 3}</li>
 * </ul>
 *
 * <p>The decision to extract also requires either a natural break (no tool_use in the
 * last assistant turn) or both the token and tool-call thresholds.
 */
public class MemoryExtractor {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryExtractor.class);

    public static final int MIN_MESSAGE_TOKENS_TO_INIT = 10_000;
    public static final int MIN_TOKENS_BETWEEN_UPDATE = 5_000;
    public static final int TOOL_CALLS_BETWEEN_UPDATES = 3;

    private final ChatClient chatClient;
    /** R473: resolves ONE session id to that session's summary file.
     *  The resolver is injected rather than computed here, because the
     *  writer and the reader must agree on the path and there must be
     *  exactly ONE derivation of it: the store owns the memory base, so
     *  the store owns the answer. */
    private final java.util.function.Function<String, Path> summaryFileResolver;
    private long lastExtractedTokens = 0;
    private boolean initialized = false;
    private int toolCallsSinceUpdate = 0;

    public MemoryExtractor(ChatClient chatClient,
                           java.util.function.Function<String, Path> summaryFileResolver) {
        this.chatClient = chatClient;
        this.summaryFileResolver = summaryFileResolver == null
                ? sid -> Path.of(".").resolve(String.valueOf(sid))
                : summaryFileResolver;
    }

    /** R473: the summary file of ONE session. */
    public Path memoryFile(String sessionId) {
        return this.summaryFileResolver.apply(sessionId);
    }

    public boolean isInitialized() { return initialized; }

    /**
     * Decide whether the current transcript warrants an extraction.
     */
    public boolean shouldExtract(List<Message> messages) {
        long tokens = estimateTokens(messages);
        if (!initialized) {
            if (tokens < MIN_MESSAGE_TOKENS_TO_INIT) return false;
            initialized = true;
        }
        boolean hasMetTokenThreshold = (tokens - lastExtractedTokens) >= MIN_TOKENS_BETWEEN_UPDATE;
        boolean hasMetToolCallThreshold = toolCallsSinceUpdate >= TOOL_CALLS_BETWEEN_UPDATES;
        boolean noToolUseInLastTurn = !hasToolCallsInLastAssistantTurn(messages);
        return (hasMetTokenThreshold && hasMetToolCallThreshold)
                || (hasMetTokenThreshold && noToolUseInLastTurn);
    }

    public void noteToolCall() { toolCallsSinceUpdate++; }

    /**
     * Run the extraction. Returns true if the summary file was
     * successfully written.
     *
     * <p>★ R473: the session id is an ARGUMENT, not a construction-time
     * constant — the extractor is a daemon-scoped singleton, and the
     * conversation it digests changes per session.
     */
    public boolean extract(List<Message> messages, String sessionId) {
        Path target = memoryFile(sessionId);
        try {
            ensureDirAndFile(target);
        } catch (IOException e) {
            LOG.warn("failed to set up session summary file: {}", e.getMessage());
            return false;
        }
        try {
            String summary = summarise(messages);
            if (summary != null && !summary.isBlank()) {
                // R473: the parent's write is the ONLY write. The old code
                // let a sandboxed subagent write the file and then
                // overwrote it with the model's prose -- so the file held
                // "done" instead of the digest.
                Files.writeString(target, summary.strip());
                lastExtractedTokens = estimateTokens(messages);
                toolCallsSinceUpdate = 0;
                return true;
            }
        } catch (Exception e) {
            LOG.warn("memory extraction failed: {}", e.getMessage());
        }
        return false;
    }

    private void ensureDirAndFile(Path target) throws IOException {
        Path dir = target.getParent();
        Files.createDirectories(dir);
        try {
            // 0o700 on the dir, 0o600 on the file (sensitive session state).
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        } catch (Exception ignored) {
            // Windows: skip POSIX permission tweak.
        }
        if (!Files.exists(target)) {
            Files.createFile(target);
            try {
                Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-------"));
            } catch (Exception ignored) {}
        }
    }

    /**
     * R473: ask the model for the digest and take its TEXT as the
     * digest.
     *
     * <p>★ WHY NO TOOL ★ the subagent used to be handed a
     * {@code file_edit} sandboxed to the summary path, and the parent's
     * subsequent {@code writeString} clobbered whatever the subagent had
     * written. With no tool, there is one writer (the parent) and one
     * content (the model's text) -- and the "subagent" is still a
     * restricted call: it sees only the transcript and it can only
     * answer with text.
     */
    private String summarise(List<Message> messages) {
        String systemPrompt = """
                You are a memory-extraction subagent. Your only job is to write a concise
                Markdown summary of the conversation. Reply with the summary itself and
                nothing else — no preamble, no "done", no commentary.

                Capture only long-term-relevant facts:
                - user preferences and constraints
                - project-specific knowledge not derivable from the code
                - decisions that affect future work
                - external references the user pointed at

                Skip:
                - one-off debugging chatter
                - tool outputs the user can re-derive
                - anything that needs a fresh read of the codebase
                """.strip();

        StringBuilder prompt = new StringBuilder("Conversation to summarise:\n\n");
        for (Message m : messages) {
            prompt.append("- [").append(m.role()).append("] ").append(m.textContent().strip()).append('\n');
        }
        prompt.append("\nReply with the Markdown summary of the conversation above.");

        List<Message> req = new ArrayList<>();
        req.add(Message.userText(prompt.toString()));

        // Run the model.
        StringBuilder out = new StringBuilder();
        // R746b: close the stream. Synchronous in-process
        // summarisation — close-only, no bounded wait (see
        // docs/R746-consumer-guard-rollout.md).
        try (Stream<org.aethercode.core.stream.StreamEvent> stream = chatClient.stream(
                req, systemPrompt, List.of())) {
            for (java.util.Iterator<org.aethercode.core.stream.StreamEvent> it = stream.iterator(); it.hasNext(); ) {
                org.aethercode.core.stream.StreamEvent ev = it.next();
                if (ev instanceof org.aethercode.core.stream.StreamEvent.TextDelta td) {
                    out.append(td.text());
                } else if (ev instanceof org.aethercode.core.stream.StreamEvent.RunEnd) {
                    break;
                }
            }
        }
        return out.toString();
    }

    static long estimateTokens(List<Message> messages) {
        long total = 0;
        for (Message m : messages) {
            for (ContentBlock b : m.content()) {
                if (b instanceof ContentBlock.TextBlock t) total += t.text().length();
                else if (b instanceof ContentBlock.ToolResultBlock r && r.content() instanceof String s) total += s.length();
            }
        }
        return total / 4;
    }

    private static boolean hasToolCallsInLastAssistantTurn(List<Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message m = messages.get(i);
            if (m.role() == Role.ASSISTANT) {
                for (ContentBlock b : m.content()) if (b instanceof ContentBlock.ToolUseBlock) return true;
                return false;
            }
            if (m.role() == Role.USER) return false;
        }
        return false;
    }
}
