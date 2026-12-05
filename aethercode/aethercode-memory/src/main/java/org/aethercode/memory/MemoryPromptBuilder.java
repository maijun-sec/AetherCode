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

import java.nio.file.Path;
import java.util.List;

/**
 * Build the system-prompt section for an agent's memory. Modelled after the TS
 * {@code buildMemoryPrompt()} in {@code src/memdir/memdir.ts}.
 *
 * <p>Composes a fixed guideline block (what to save, what not to save, how to save) with the
 * live content of the {@code MEMORY.md} entrypoint, truncated to the cap.
 *
 * <p>★ R419h: THIS CLASS NOW HAS A PRODUCTION CALLER ★ it had
 * none: the engine injected the RECALLED files but never told the
 * agent that it HAS a file-based memory, nor how to maintain it.
 * The topic files the recall looks for are written BY THE AGENT —
 * with no instructions, nothing ever wrote them, so the whole
 * {@code .md} recall path had nothing to recall.
 *
 * <p>★ WHY THE RECALL IS NOT HERE ★ the recall belongs to the
 * caller: the engine owns the "already surfaced in this session"
 * dedup and the lifecycle's audit hook, and it renders the
 * recalled files itself. A builder that also recalled would put
 * the same file in the prompt twice. So this class builds the
 * GUIDANCE and the entrypoint, and the caller owns the content.
 */
public final class MemoryPromptBuilder {

    private MemoryPromptBuilder() {}

    /**
     * Build the memory guidance + the live entrypoint index.
     *
     * @param agentType the agent the memory belongs to
     * @param scope     the scope the memory directory belongs to
     * @param memoryDir the memory directory (it must exist — the
     *                  guidance tells the agent to write into it
     *                  directly)
     */
    public static String build(String agentType, MemoryScope scope, Path memoryDir) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Persistent Agent Memory (").append(scope.name().toLowerCase()).append(")\n\n");
        sb.append("You have a persistent, file-based memory system at `").append(memoryDir).append("`.\n");
        sb.append("The directory already exists — write to it directly, do not call `mkdir` first.\n\n");

        sb.append("## Types of memory\n");
        sb.append("- user: cross-project preferences and recurring constraints\n");
        sb.append("- feedback: corrections the user has made to your behaviour\n");
        sb.append("- project: knowledge specific to the current project\n");
        sb.append("- reference: pointers to external docs / URLs\n\n");

        sb.append("## What NOT to save\n");
        sb.append("- anything derivable from reading the code\n");
        sb.append("- ephemeral session state\n");
        sb.append("- duplicate entries — update existing memories instead\n\n");

        sb.append("## How to save\n");
        sb.append("1. Write each memory to its own file `").append(memoryDir).append("/<topic>.md`.\n");
        sb.append("2. Add a single-line index entry in `MEMORY.md` with a short description.\n");
        // R419i (B3): the importance factor needs a source, and only the
        // agent can write one — the topic files are the agent's own.
        sb.append("3. Start the file with `importance: <0..1>` — how much it matters.\n");
        sb.append("   The recall ranks memories by relevance, recency and this score,\n");
        sb.append("   so a file without one is treated as \"not scored\", not as \"trivial\".\n");
        sb.append("4. To recall, use the `file_read` tool on the topic file.\n\n");

        sb.append("## Current scope\n");
        sb.append("agent: ").append(agentType).append("\n");
        sb.append("scope: ").append(scope.name().toLowerCase()).append("\n\n");

        // Append the live entrypoint.
        Path entry = MemoryPaths.entrypoint(memoryDir);
        String content = MemoryEntrypoint.readTruncated(entry);
        sb.append("## ").append(MemoryPaths.ENTRYPOINT_NAME).append("\n\n");
        if (content.isBlank()) {
            sb.append("Your MEMORY.md is currently empty. When you save new memories, they will appear here.\n");
        } else {
            sb.append(content);
        }
        return sb.toString();
    }
}
