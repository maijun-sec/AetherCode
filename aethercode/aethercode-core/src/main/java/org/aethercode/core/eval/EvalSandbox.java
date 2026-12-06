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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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

import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * R419x: the CONFINED tool pool one eval run gets.
 *
 * <p>★ WHY THIS EXISTS ★ before this round the eval engine was
 * deliberately offered <b>no tools at all</b>. That was a defensible
 * safety boundary — an eval RPC is reachable by whoever can reach the
 * daemon, so a run that can call tools could touch the user's files —
 * but it cost the evaluation its whole point:
 *
 * <ul>
 *   <li>the trace was <b>empty</b>, so every trace-based check had
 *       nothing to observe and reported {@code no_signal};</li>
 *   <li>{@code files_were_moved} could never be checked at all: the
 *       runner did not execute anything, so it could not see a file
 *       move;</li>
 *   <li>the run measured a bare text completion, not an agent that
 *       works on files.</li>
 * </ul>
 *
 * <p>So the boundary becomes a <b>sandbox</b> instead of an absence:
 * the run gets the real product tools, but every path they touch is
 * rewritten into a fresh, empty, per-run directory.
 *
 * <p>★ THE BOUNDARY LIVES HERE, NOT IN THE CALLER ★ the tool
 * INSTANCES come from the daemon (the product's own tool pool), but
 * the rules about which tools are allowed and which paths they may
 * touch are decided here, in core. A caller that could widen the
 * sandbox would be a caller that could turn an eval into a way to
 * write to the user's workspace — so the allowlist is a constant, and
 * the one place a caller may name tools ({@link #at}) can only
 * SHRINK it. The path rule is not a parameter at all.
 *
 * <p>★ THE PATH RULE IGNORES THE USER'S ESCAPE HATCH ★ the product's
 * own boundary ({@code SessionPaths.isInsideSession}) honours
 * {@code AETHERCODE_ALLOW_ANY_PATH=1} — a user who sets it is saying
 * "I know what I am doing". An eval run is not a user: it is a
 * machine-driven caller that the daemon exposed to whoever can reach
 * it. This class therefore does NOT consult that variable, and the
 * test suite pins that it does not (a source-level assertion, because
 * the variable is an environment variable and cannot be flipped
 * inside a unit test).
 *
 * <p>★ WHY THE POLICY REWRITES THE PATH ★ checking is not enough. A
 * relative path is resolved by the tool against its own base — and
 * the tool's base is the session's working directory, not this
 * sandbox. So a check that only inspected the path would say "inside
 * the sandbox" while the tool wrote somewhere else. The policy
 * therefore REWRITES every path argument to its absolute form inside
 * the sandbox ({@code PermissionResult.Allow.updatedInput}), so the
 * tool has no base to get wrong. The sandbox directory is also the
 * run's working directory, so both resolutions agree.
 */
public final class EvalSandbox {

    /**
     * The tools an eval run may call.
     *
     * <p>★ WHY THIS SET ★ it falls into two kinds, and each kind is
     * safe for a different reason:
     *
     * <ul>
     *   <li>the five file tools — every path they touch is REWRITTEN
     *       into the sandbox by {@link #policy()}, so their whole
     *       effect is a path the sandbox controls;</li>
     *   <li>the two run-bound tools — {@code todo_write} writes the
     *       run's OWN in-memory todo list (the product's tool reads the
     *       {@code AppState} from the call context, and the context
     *       carries the run's, not the session's), and
     *       {@code spawn_agent} delegates to the ENGINE's sub-agent
     *       engine — which the eval wires to a confined one (see
     *       {@link EvalSubagentEngine}). Neither reaches the
     *       filesystem, the network, or the user's session.</li>
     * </ul>
     *
     * <p>★ WHAT IS STILL NOT HERE ★ the shell is NOT here and cannot
     * be: a shell escapes any path rule by running a program, so a
     * sandbox that offers {@code bash} offers nothing. The network
     * tools are not here: an eval that can reach the network is not a
     * measurement of this agent.
     *
     * <p>★ R420e: GROWING THIS SET IS A DECISION ★ it grew from five
     * names to seven, on purpose, so the evaluation could ask the
     * multi-agent question at all. The two new names are safe only
     * because of what the eval WIRES around them — which is why the
     * wiring is not optional and not the caller's to choose.
     */
    public static final Set<String> DEFAULT_ALLOWED_TOOLS =
            Set.of("file_read", "file_write", "file_edit", "glob", "grep",
                    EvalMetricApplicability.TODO_TOOL, EvalMetricApplicability.SPAWN_TOOL);

    /**
     * ★ R420e: THE INPUT KEYS THAT MUST NOT CARRY A "TRUE" ★ the
     * delegation tool may not run in the background: a background
     * sub-agent is a daemon thread that outlives the run, and the
     * sandbox directory is deleted when the run ends — so it would
     * keep working against a directory that is no longer there, and
     * it would keep spending money after the run was accounted for.
     *
     * <p>★ WHY IT IS DENIED AND NOT IGNORED ★ "the model was told not
     * to" is not a boundary — it is a request. A machine-driven caller
     * has no prompt to answer, so the rule has to be in the gate.
     */
    private static final String BACKGROUND_KEY = "background";

    /**
     * The input keys that carry a filesystem path.
     *
     * <p>★ WHY THESE THREE ★ they are the keys the product's own
     * file tools use: {@code file_path} ({@code file_read},
     * {@code file_write}, {@code file_edit}) and {@code base_dir}
     * ({@code glob}, {@code grep}). {@code path} is included as a
     * belt-and-braces entry: an unknown tool that takes a path under
     * a different key must not slip past, and the allowlist already
     * keeps unknown tools out — this key is the second layer, not the
     * first.
     */
    public static final Set<String> PATH_KEYS = Set.of("file_path", "base_dir", "path");

    private final Path root;
    private final Set<String> allowedTools;

    private EvalSandbox(Path root, Set<String> allowedTools) {
        this.root = root.toAbsolutePath().normalize();
        this.allowedTools = Set.copyOf(allowedTools);
    }

    /**
     * Create a fresh, empty sandbox directory for one run.
     *
     * @param runKey  identifies the run; it only shapes the directory name
     * @param parent  where the directory is created; null means the
     *                system temp directory
     */
    public static EvalSandbox create(String runKey, Path parent) throws IOException {
        Path base = parent != null ? parent : Path.of(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(base);
        String safe = runKey == null ? "run" : runKey.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() > 40) safe = safe.substring(0, 40);
        Path dir = Files.createTempDirectory(base, "aethercode-eval-" + safe + "-");
        return new EvalSandbox(dir, DEFAULT_ALLOWED_TOOLS);
    }

    /**
     * Use an EXISTING directory as the sandbox. For tests, and for a
     * caller that wants to inspect the artifacts afterwards.
     *
     * <p>★ R419z: THE ALLOWLIST CAN ONLY SHRINK ★ this used to take
     * the allowed tools at face value, so a caller could hand it
     * {@code Set.of("bash")} and get a sandbox that runs the shell —
     * a widening hole in exactly the class whose whole job is to be
     * the narrow one. The effective allowlist is now the
     * INTERSECTION of what was asked for and
     * {@link #DEFAULT_ALLOWED_TOOLS}: a caller can ask for less, never
     * for more. The rule is the same shape as {@link #narrow}: the
     * boundary only ever removes.
     *
     * @param root         the directory to use
     * @param allowedTools the tools the caller wants; null means the
     *                     default set, and anything outside the
     *                     default set is dropped
     */
    public static EvalSandbox at(Path root, Set<String> allowedTools) throws IOException {
        Files.createDirectories(root);
        return new EvalSandbox(root, onlyAllowed(allowedTools));
    }

    /**
     * ★ R419z: THE INTERSECTION ★ the requested tools minus everything
     * the default allowlist does not have. An empty request means "no
     * tools at all" — which is a legitimate (if useless) sandbox, and
     * it is NOT the same as "no request", which means "the default
     * set". The two are different answers, so they are not collapsed.
     */
    private static Set<String> onlyAllowed(Set<String> requested) {
        if (requested == null) return DEFAULT_ALLOWED_TOOLS;
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String name : requested) {
            if (name != null && DEFAULT_ALLOWED_TOOLS.contains(name)) out.add(name);
        }
        return out.isEmpty() ? Set.of() : Set.copyOf(out);
    }

    /** the sandbox directory — also the run's working directory */
    public Path root() {
        return root;
    }

    /** the tools this sandbox allows */
    public Set<String> allowedTools() {
        return allowedTools;
    }

    /**
     * Narrow a tool pool to the tools this sandbox allows.
     *
     * <p>★ WHY THE MODEL MUST NOT SEE THE OTHERS ★ the model is
     * shown the pool. A tool it can see but cannot call is a tool it
     * will try and fail to call — every such attempt is a wasted
     * turn and a trace entry that looks like a model error rather
     * than a sandbox decision.
     *
     * <p>★ R419z: THE POOL ONLY SHRINKS ★ this returns a SUBSET of
     * what it was given, and the subset is drawn from the allowlist —
     * so there is no argument a caller can pass that makes the
     * sandbox offer more than {@link #DEFAULT_ALLOWED_TOOLS}. The
     * sandbox's job is to remove, and this is where it does it.
     */
    public List<Tool> narrow(List<Tool> pool) {
        if (pool == null || pool.isEmpty()) return List.of();
        List<Tool> out = new ArrayList<>();
        for (Tool t : pool) {
            if (t == null) continue;
            if (allowedTools.contains(t.name())) out.add(t);
        }
        return List.copyOf(out);
    }

    /**
     * The gate every tool call passes through.
     *
     * <p>Two rules: the tool must be allowed, and every path it
     * names must land inside the sandbox. A path that lands inside
     * is REWRITTEN to its absolute form, so the tool cannot resolve
     * it against some other base.
     */
    public PermissionPolicy policy() {
        return (tool, input, ctx) -> {
            String name = tool == null ? "" : String.valueOf(tool.name());
            if (!allowedTools.contains(name)) {
                return CompletableFuture.completedFuture(PermissionResult.Deny.of(
                        "tool '" + name + "' is not available inside an eval sandbox "
                        + "(available: " + String.join(", ", new TreeSet<>(allowedTools)) + ")"));
            }
            Map<String, Object> args = input == null ? Map.of() : input;
            // ★ R420e: NO BACKGROUND DELEGATION ★ a background sub-agent
            // outlives the run — and with it the sandbox directory.
            if (EvalMetricApplicability.SPAWN_TOOL.equals(name)
                    && Boolean.TRUE.equals(args.get(BACKGROUND_KEY))) {
                return CompletableFuture.completedFuture(PermissionResult.Deny.of(
                        "background delegation is not available inside an eval sandbox: "
                        + "the sub-agent would outlive the run and the sandbox directory "
                        + "it works in"));
            }
            Map<String, Object> rewritten = new java.util.LinkedHashMap<>(args);
            for (String key : PATH_KEYS) {
                Object raw = args.get(key);
                if (!(raw instanceof String s) || s.isBlank()) continue;
                Path target = resolve(s);
                if (!contains(target)) {
                    return CompletableFuture.completedFuture(PermissionResult.Deny.of(
                            "path '" + s + "' is outside the eval sandbox (" + root + ")"));
                }
                rewritten.put(key, target.toString());
            }
            return CompletableFuture.completedFuture(new PermissionResult.Allow(rewritten));
        };
    }

    /**
     * Resolve a path the way the sandbox sees it: relative paths are
     * relative to the sandbox root, absolute paths stay absolute.
     */
    public Path resolve(String raw) {
        if (raw == null || raw.isBlank()) return root;
        Path p;
        try {
            p = Path.of(raw);
        } catch (RuntimeException e) {
            return root.resolve("__invalid__").normalize();
        }
        if (p.isAbsolute()) return p.toAbsolutePath().normalize();
        return root.resolve(p).toAbsolutePath().normalize();
    }

    /**
     * Is this path inside the sandbox?
     *
     * <p>★ FAIL CLOSED ★ a path that exists but cannot be resolved
     * (a broken symlink, a permission error) is treated as OUTSIDE.
     * The other answer — "we cannot tell, so allow it" — would make
     * the sandbox's answer depend on the filesystem's mood.
     */
    public boolean contains(Path target) {
        if (target == null) return false;
        Path abs = target.toAbsolutePath().normalize();
        if (!abs.startsWith(root)) return false;
        try {
            if (Files.exists(abs)) {
                Path real = abs.toRealPath();
                Path rootReal = root.toRealPath();
                return real.startsWith(rootReal);
            }
        } catch (IOException e) {
            return false;
        }
        return true;
    }

    /**
     * The files the run left behind, as paths relative to the sandbox
     * root. This is what makes a {@code files_were_moved} check
     * observable: the runner can finally SEE what the run did.
     */
    public List<String> listFiles() {
        if (!Files.isDirectory(root)) return List.of();
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /**
     * Delete the sandbox directory and everything in it. Best effort:
     * a locked file must not fail the eval.
     */
    public void close() {
        if (!Files.exists(root)) return;
        try (Stream<Path> s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (IOException ignored) {
            // best effort
        }
    }
}
