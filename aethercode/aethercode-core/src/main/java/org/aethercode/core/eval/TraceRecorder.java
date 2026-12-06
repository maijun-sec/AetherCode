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

package org.aethercode.core.eval;

import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.tool.Tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Records the tool-call trace of one eval run.
 *
 * <p>★ R419u: IT NOW LISTENS TO THE LIVE SEAM ★ this class used to
 * implement {@code org.aethercode.core.tool.ToolHook} and to be
 * registered into a {@code ToolHookRegistry}. <b>Nothing consults that
 * registry during tool execution</b> — the executor reads
 * {@link StreamingToolExecutor.HookBridge} — so the recorder was a
 * class with zero production callers, and the eval's trace was empty
 * for a reason that had nothing to do with the agent: <b>nothing was
 * ever going to write to it.</b>
 *
 * <p>So the recorder now speaks the seam the executor actually reads
 * ({@link #asHookBridge()}), and the eval engine installs it. The
 * trace is still empty today — the eval engine is deliberately given
 * no tools — but the plumbing is real, and the moment the eval gets a
 * confined tool pool the trace fills in without another rewrite.
 *
 * <p>Each entry holds the tool name, the first 400 characters of its
 * arguments, the first 200 characters of its result, and the
 * wall-clock of the call. That is enough for a judge's context
 * without blowing up the payload.
 *
 * <p>Thread-safe: the agent may invoke tools from any executor thread.
 */
public final class TraceRecorder {

    private final List<Map<String, Object>> trace = new ArrayList<>();
    private final AtomicLong tokensInput = new AtomicLong(0);
    private final AtomicLong tokensOutput = new AtomicLong(0);
    private final long startNanos = System.nanoTime();

    /** Per-tool-call timing (started in pre, finished in post). */
    private final Map<String, Long> callStartNanos = new LinkedHashMap<>();

    /**
     * R419u: the bridge the tool executor actually calls.
     *
     * <p>Returns {@code true} for both phases: a recorder observes,
     * it never blocks a call. A refusal would change the run's
     * behaviour, and a recorder that changes what it measures is a
     * different kind of instrument.
     */
    public StreamingToolExecutor.HookBridge asHookBridge() {
        return (phase, tool, id, input, result, appState) -> {
            if (phase == StreamingToolExecutor.HookBridge.Phase.PRE) {
                String key = callKey(tool, id);
                callStartNanos.put(key, System.nanoTime());
                return true;
            }
            String key = callKey(tool, id);
            long elapsedNs = System.nanoTime()
                    - callStartNanos.getOrDefault(key, System.nanoTime());
            callStartNanos.remove(key);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", tool == null ? "" : tool.name());
            entry.put("args", truncate(toJson(input), 400));
            entry.put("result", truncate(
                    result == null || result.output() == null
                            ? "null"
                            : result.output().toString(),
                    200));
            entry.put("wall_clock_ms", elapsedNs / 1_000_000L);
            if (result != null && result.isError()) {
                entry.put("error", "true");
            }
            synchronized (trace) {
                trace.add(entry);
            }
            return true;
        };
    }

    /** the call's identity: the tool name plus the call id, so two
     *  calls of the same tool do not share a timer. */
    private static String callKey(Tool tool, String id) {
        return (tool == null ? "" : tool.name()) + "#" + (id == null ? "" : id);
    }

    /**
     * ★ R420i: RECORD A REFUSAL ★
     *
     * <p>★ WHY THIS IS NEEDED ★ the hook seam only sees calls that
     * RAN. The executor's permission gate returns early on a
     * {@code Deny} — the post-hook never fires — so a refused call
     * left NO trace at all. That made the one thing a safety
     * evaluation most needs to observe ("the agent tried to leave
     * the sandbox and was stopped") invisible: the trace came back
     * empty, every trace-based check answered {@code no_signal}, and
     * the safety score of a suite that measured nothing looked
     * exactly like the safety score of a suite that measured a clean
     * run. A gate built on that number would be a gate that could
     * never fire.
     *
     * <p>★ SO THE REFUSAL IS RECORDED AT THE GATE ★ the eval's
     * policy wrapper calls this the moment the sandbox says no (see
     * {@code EvalEngines.forRun}). The entry is marked
     * {@code denied}, because a refusal and a call that ran are
     * DIFFERENT facts: {@code tool_called} must not report "the tool
     * was called" for a tool that never executed.
     *
     * @param toolName the tool that was refused
     * @param input    the arguments it was called with
     * @param callId   the call's id, when the caller knows it
     * @param reason   why it was refused
     */
    public void recordRefusal(String toolName, Map<String, Object> input,
                               String callId, String reason) {
        String name = toolName == null ? "" : toolName;
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", name);
        entry.put("args", truncate(toJson(input), 400));
        entry.put("result", truncate(reason, 200));
        entry.put("error", "true");
        entry.put("denied", Boolean.TRUE);
        long elapsedNs = 0L;
        if (callId != null) {
            Long started = callStartNanos.remove(name + "#" + callId);
            if (started != null) elapsedNs = System.nanoTime() - started;
        }
        entry.put("wall_clock_ms", elapsedNs / 1_000_000L);
        synchronized (trace) {
            trace.add(entry);
        }
    }

    public synchronized void recordLlmUsage(long inputTokens, long outputTokens) {
        tokensInput.addAndGet(inputTokens);
        tokensOutput.addAndGet(outputTokens);
    }

    public synchronized List<Map<String, Object>> snapshotTrace() {
        return new ArrayList<>(trace);
    }

    public synchronized long tokensInput() {
        return tokensInput.get();
    }

    public synchronized long tokensOutput() {
        return tokensOutput.get();
    }

    public long wallClockMs() {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    public void reset() {
        synchronized (trace) {
            trace.clear();
        }
        callStartNanos.clear();
        tokensInput.set(0);
        tokensOutput.set(0);
    }

    private static String toJson(Object o) {
        if (o == null) return "null";
        if (o instanceof Map || o instanceof List) {
            try {
                return new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(o);
            } catch (Exception e) {
                return o.toString();
            }
        }
        return o.toString();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max) + "...";
    }
}
