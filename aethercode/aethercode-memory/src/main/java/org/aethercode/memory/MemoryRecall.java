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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Lightweight "which memory files matter right now" selector. Modelled after the TS
 * {@code memdir/findRelevantMemories.ts}.
 *
 * <p>Pipeline:
 * <ol>
 *   <li>Scan the memory directory for {@code *.md} files (excluding the entrypoint itself)</li>
 *   <li>Read each file's first 5 lines as a "manifest" (filename + short description)</li>
 *   <li>Score each candidate by the THREE-FACTOR ranking of {@link MemoryRanker}:
 *       relevance to the current input, recency, and the importance the file
 *       records — the topic files and the structured entries are ranked by the
 *       same rule</li>
 *   <li>Keep at most {@link #MAX_RECALL} files; defer to a side-query LLM call to pick
 *       the final top N if there are too many candidates</li>
 *   <li>Read the chosen files and return their full text</li>
 * </ol>
 *
 * <p>The scorer is intentionally tiny — no embeddings, no vector store. It works because
 * memory files are small, the entrypoint already filters aggressively, and the model is
 * strong enough to make sense of the manifest.
 */
public class MemoryRecall {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryRecall.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Max files recalled per turn. Matches the TS constant. */
    public static final int MAX_RECALL = 5;
    /** Soft cap on characters per file read into the prompt. */
    public static final int MAX_FILE_CHARS = 8_000;
    /** Header lines to read for the manifest. */
    public static final int MANIFEST_HEADER_LINES = 5;
    /** Threshold above which we ask the side-query LLM to disambiguate. */
    public static final int CANDIDATE_THRESHOLD = MAX_RECALL * 3;

    private final ChatClient sideClient; // nullable — falls back to lexical only

    public MemoryRecall(ChatClient sideClient) {
        this.sideClient = sideClient;
    }

    /** Convenience constructor for tests / callers that don't have a side client. */
    public MemoryRecall() { this(null); }

    public static final class RecalledFile {
        public final Path path;
        public final String name;
        public final String manifest;       // first 5 lines, used for display
        public final String content;        // full text up to MAX_FILE_CHARS
        public final double score;
        public RecalledFile(Path path, String name, String manifest, String content, double score) {
            this.path = path; this.name = name; this.manifest = manifest;
            this.content = content; this.score = score;
        }
    }

    /**
     * Choose up to {@link #MAX_RECALL} memory files relevant to the current turn.
     *
     * <p>R419i (B3): the ordering is now the THREE-FACTOR ranking of
     * {@link MemoryRanker} — relevance, recency, and the importance the
     * file records — so a topic file is judged by the same rules as a
     * structured entry.
     *
     * @param memoryDir     the memory directory (user / project / local)
     * @param currentInput  the user's current input
     * @param recentTools   names of tools the user has used recently
     * @param alreadySurfaced paths already injected this session, so we don't re-inject
     */
    public List<RecalledFile> recall(Path memoryDir, String currentInput,
                                    List<String> recentTools, List<Path> alreadySurfaced) {
        return recall(memoryDir, "user", currentInput, recentTools, alreadySurfaced);
    }

    /** as {@link #recall(Path, String, List, List)}, with an explicit scope label. */
    public List<RecalledFile> recall(Path memoryDir, String scope, String currentInput,
                                    List<String> recentTools, List<Path> alreadySurfaced) {
        List<MemoryRanker.Candidate> pool = candidates(memoryDir, scope, alreadySurfaced);
        if (pool.isEmpty()) return List.of();
        List<MemoryRanker.Ranked> ranked = MemoryRanker.rank(pool, currentInput, recentTools);

        if (ranked.size() <= MAX_RECALL) {
            return ranked.stream().map(MemoryRecall::load).toList();
        }
        if (ranked.size() <= CANDIDATE_THRESHOLD || sideClient == null) {
            return ranked.subList(0, MAX_RECALL).stream().map(MemoryRecall::load).toList();
        }
        // Disambiguate via side query.
        List<String> chosen = disambiguate(ranked);
        if (chosen.isEmpty()) {
            return ranked.subList(0, MAX_RECALL).stream().map(MemoryRecall::load).toList();
        }
        List<RecalledFile> out = new ArrayList<>();
        for (String name : chosen) {
            ranked.stream().filter(r -> r.candidate().title().equals(name)).findFirst()
                    .ifPresent(r -> out.add(load(r)));
        }
        return out;
    }

    /**
     * Collect the topic-file candidates under a memory directory.
     *
     * <p>R419i: this is the COLLECTOR half of the unified ranking. The
     * engine pools these candidates with the structured entries and
     * ranks them together, so a file and an entry compete in one list
     * instead of two lists ordered by two different rules.
     *
     * @param scope the scope label to carry on the candidates
     */
    public static List<MemoryRanker.Candidate> candidates(Path memoryDir, String scope,
                                                          List<Path> alreadySurfaced) {
        List<MemoryRanker.Candidate> out = new ArrayList<>();
        if (memoryDir == null || !Files.isDirectory(memoryDir)) return out;
        try (Stream<Path> stream = Files.list(memoryDir)) {
            for (Path p : (Iterable<Path>) () -> stream.iterator()) {
                String fn = p.getFileName().toString();
                if (!fn.endsWith(".md")) continue;
                if (fn.equals(MemoryPaths.ENTRYPOINT_NAME)) continue;
                // R419h: the PROJECT memory file lives in the same
                // directory and is not a topic file — the engine
                // injects it at the top of the prompt on its own
                // (buildProjectMemorySection). Recalling it here
                // would put the same content in the prompt twice.
                if (fn.equals(ProjectMemoryStore.FILENAME)) continue;
                if (alreadySurfaced != null && alreadySurfaced.contains(p.toAbsolutePath())) continue;
                String manifest = readManifest(p);
                Instant stamp = null;
                try {
                    stamp = Files.getLastModifiedTime(p).toInstant();
                } catch (IOException ignored) {}
                out.add(new MemoryRanker.Candidate(
                        MemoryRanker.Kind.FILE,
                        p.toAbsolutePath().toString(),
                        scope, fn, manifest, stamp,
                        parseImportance(manifest), "",
                        // -1 = this candidate has NO access signal at all.
                        // A topic file is not "never accessed" — it is
                        // not something the access counter counts.
                        -1,
                        // ★ THE TEXT IS UNKNOWN WHEN THE READ FAILED ★
                        // not "the file is empty" — the ranker imputes
                        // that instead of scoring the memory as
                        // irrelevant.
                        manifest != null));
            }
        } catch (IOException e) {
            LOG.warn("memory scan failed: {}", e.getMessage());
        }
        return out;
    }

    /**
     * R419i: the importance a topic file records at its head.
     *
     * <p>The format is one line, e.g. {@code importance: 0.8}. It is what
     * gives the importance factor a real source on the FILE side: the
     * topic files are written BY THE AGENT, so the agent can say how
     * important a memory is. An absent line means "not recorded", not
     * "unimportant" — see {@link MemoryRanker} for why the two are not
     * the same thing on the retrieval path.
     */
    private static final Pattern IMPORTANCE = Pattern.compile(
            "(?im)^[ \\t]*(?:importance|utility)[ \\t]*[:=][ \\t]*([0-9]*\\.?[0-9]+)[ \\t]*$");

    private static Double parseImportance(String manifest) {
        if (manifest == null) return null;
        Matcher m = IMPORTANCE.matcher(manifest);
        if (!m.find()) return null;
        try {
            double v = Double.parseDouble(m.group(1));
            if (v < 0) return 0.0;
            return v > 1 ? 1.0 : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Read the file's manifest — the first {@link #MANIFEST_HEADER_LINES}
     * lines.
     *
     * <p>★ A FAILED READ IS "UNKNOWN", NOT "EMPTY" ★ the old version
     * caught the IOException and returned {@code ""}, which made the
     * file look like a memory with no content at all: no relevance, no
     * importance — the WORST candidate in the pool, decided by a
     * technicality. A file that could not be read right now is a memory
     * whose relevance is UNKNOWN, and the ranker imputes that (see
     * {@link MemoryRanker#relevance}). The failure is also LOGGED —
     * a swallowed read error is invisible, and an invisible one is
     * mistaken for "the file is empty".
     *
     * <p>★ ONE RETRY ★ a read that fails on a file we just wrote is
     * usually a transient lock (Windows share modes, an indexer); it
     * clears immediately, so one retry recovers the real signal.
     *
     * @return the manifest, or {@code null} when the file could not be read
     */
    private static String readManifest(Path p) {
        IOException first = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                List<String> lines = Files.readAllLines(p);
                int n = Math.min(MANIFEST_HEADER_LINES, lines.size());
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < n; i++) sb.append(lines.get(i)).append('\n');
                return sb.toString().trim();
            } catch (IOException e) {
                if (first == null) first = e;
                if (attempt == 1) break;   // no more tries — do not sleep
                // a transient lock clears on its own — one more try
                try { Thread.sleep(5); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        LOG.warn("memory file could not be read — its relevance is UNKNOWN, "
                + "not zero: {} ({})", p, first == null ? "unknown" : first.toString());
        return null;
    }

    /** true iff a side-query client is wired (the LLM disambiguation can run). */
    public boolean hasSideClient() { return sideClient != null; }

    /**
     * R419i: let the side-query LLM pick the memory FILES that matter.
     *
     * <p>★ WHY THIS IS STILL HERE ★ the unified ranking replaced the old
     * file path as the production path, and with it went the side-query
     * disambiguation — a capability that would otherwise have become
     * "implemented, registered, and called by nobody". The engine calls
     * this when the pool is large enough to be worth asking about.
     *
     * @param question the user's current input
     * @param ranked   the ranked candidates (the FILE ones are shown to
     *                 the side query)
     * @return the titles the side query picked; empty when it could not
     *         decide
     */
    public List<String> pickFiles(String question, List<MemoryRanker.Ranked> ranked) {
        if (sideClient == null || ranked == null || ranked.isEmpty()) return List.of();
        List<MemoryRanker.Ranked> files = new ArrayList<>();
        for (MemoryRanker.Ranked r : ranked) {
            if (r.candidate().kind() == MemoryRanker.Kind.FILE) files.add(r);
        }
        if (files.isEmpty()) return List.of();
        return disambiguate(files);
    }

    private List<String> disambiguate(List<MemoryRanker.Ranked> ranked) {
        // Side query: ask the LLM to pick the most relevant files given the current input.
        // Falls back to "first 5 by score" if the side query times out.
        StringBuilder prompt = new StringBuilder();
        prompt.append("Pick the 5 most relevant memory files for the question below. ");
        prompt.append("Return a JSON object: {\"files\": [\"name1.md\", \"name2.md\", ...]}. ");
        prompt.append("Only include files that are actually relevant. If none are relevant, return {\"files\": []}.\n\n");
        prompt.append("Question: ").append("<see manifest below>").append("\n\nFiles:\n");
        for (MemoryRanker.Ranked r : ranked) {
            MemoryRanker.Candidate c = r.candidate();
            prompt.append("- ").append(c.title()).append(" — ").append(c.text().replace("\n", " ")).append('\n');
        }
        List<Message> req = new ArrayList<>();
        req.add(Message.userText(prompt.toString()));
        StringBuilder out = new StringBuilder();
        try (Stream<StreamEvent> stream = sideClient.stream(req,
                "You rank memory files. Return strict JSON.", List.of())) {
            for (java.util.Iterator<StreamEvent> it = stream.iterator(); it.hasNext(); ) {
                StreamEvent ev = it.next();
                if (ev instanceof StreamEvent.TextDelta td) out.append(td.text());
                else if (ev instanceof StreamEvent.RunEnd) break;
            }
        } catch (Exception e) {
            LOG.warn("side query failed: {}", e.getMessage());
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(out.toString());
            JsonNode arr = root.path("files");
            if (!arr.isArray()) return List.of();
            List<String> picked = new ArrayList<>();
            arr.forEach(n -> picked.add(n.asText()));
            return picked;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static RecalledFile load(MemoryRanker.Ranked r) {
        MemoryRanker.Candidate c = r.candidate();
        String content;
        try {
            content = Files.readString(Path.of(c.id()));
        } catch (IOException e) {
            content = c.text();
        }
        if (content.length() > MAX_FILE_CHARS) {
            content = content.substring(0, MAX_FILE_CHARS) + "\n… (truncated)";
        }
        return new RecalledFile(Path.of(c.id()), c.title(), c.text(), content, r.factors().total());
    }

    /** Format the recall as a system-prompt section the model can read. */
    public static String render(List<RecalledFile> files) {
        if (files == null || files.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("# Relevant memories (auto-recalled)\n");
        for (RecalledFile f : files) {
            sb.append("\n## ").append(f.name).append("\n\n");
            sb.append(f.content).append("\n");
        }
        return sb.toString();
    }
}
