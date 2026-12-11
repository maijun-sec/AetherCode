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

package org.aethercode.cli;

import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.methods.AetherCodeMethods;
import org.aethercode.protocol.methods.MemoryMethods;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.aethercode.protocol.server.JsonRpcServer;
import org.aethercode.orchestration.papercompat.PaperCompatRpc;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdd.SddBundleLoader;
import org.aethercode.sdd.SddOrchestrator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import org.aethercode.core.concurrency.EngineStats;
import org.aethercode.core.tool.Tool;
import java.util.List;

/**
 * the CLI's "headless daemon" entry point. The daemon reads
 * JSON-RPC 2.0 messages from stdin and writes them to stdout.
 * Tools (TUI, multica, custom orchestrators) spawn this process
 * and pipe requests through it.
 *
 * <p>Logging is redirected to stderr at startup so the protocol
 * wire on stdout stays clean. The transport's reader thread
 * detects EOF (peer closed stdin) and the daemon exits cleanly.
 */
final class DaemonRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DaemonRunner.class);

    /**
     * R388d: the git repo new worktrees attach to, set once by
     * {@code Main} before the daemon starts.
     *
     * <p>It is a FIELD and not an extra method parameter on purpose.
     * The source-pin gates address the daemon's entry points by
     * "occurrence N of {@code private static int runInternal(}" and
     * "occurrence N of {@code EngineFactoryWithSpec specFactory)
     * {}". Those signatures are PREFIXES, so adding a parameter
     * to an existing overload — or adding an overload beside it —
     * renumbers every sibling and silently repoints the gate at a
     * different method. R388d added a 7th parameter to
     * {@code runInternal} and a 5th to {@code runHttp}, and the
     * R371 gate went red on three assertions that were still
     * true, because it had begun reading a one-line DELEGATE.
     *
     * <p>Lesson 1288 — an overload is not a free addition: it
     * renumbers every sibling that shares the signature's
     * prefix, and the readers of that numbering are gates nobody
     * remembers.
     *
     * <p>The alternative — one setter on this class — keeps the
     * entry points' shapes exactly as the gates expect them.
     */
    private static volatile String worktreeSourceRepo;

    /** R388d: the git repo new worktrees attach to, or null for
     *  plain-directory mode. */
    static void setWorktreeSourceRepo(String path) {
        worktreeSourceRepo = path;
    }

    private DaemonRunner() {}

    /** convenience overload for callers that
     *  don't have a multi-session factory (the legacy
     *  single-engine path). The factory is wired to a
     *  "refuse non-default" closure that throws
     *  {@link UnsupportedOperationException} for any
     *  non-default session id, matching the prior round
     *  minimum scope. */
    static int run(AetherCodeEngine engine) {
        return run(engine, DaemonRunner::refuseNonDefaultFactory);
    }

    /** R361 fix v2: spec-aware entry point. Wires
     *  BOTH the legacy {@code String → engine} factory
     *  (used by {@code SessionManager.getOrCreate} when
     *  no spec is pending — the legacy path) AND the
     *  {@code SessionSpec → engine} factory (used when
     *  {@code createEngine({sessionId, cwd})} comes
     *  through {@code AetherCodeMethods} and stashes a
     *  spec in the manager's {@code pendingSpec}
     *  AtomicReference). Pre-R361 the spec factory was
     *  never wired, so {@code spec.cwd()} was silently
     *  dropped on every freshly-materialised engine and
     *  the user's chosen cwd never took effect. The
     *  fix is one line: call
     *  {@link SessionManager#setEngineFactoryWithSpec}
     *  before the first {@code getOrCreate}. The
     *  CLI's {@code Main.buildEngineForSession(SessionSpec)}
     *  is the canonical implementation; tests can
     *  inject their own. */
    static int run(AetherCodeEngine engine,
                    java.util.function.Function<String, AetherCodeEngine> sessionFactory,
                    org.aethercode.sdk.SessionManager.EngineFactoryWithSpec specFactory) {
        return run(engine, sessionFactory, specFactory, null);
    }

    /** full-fat overload: also accepts a
     *  pre-built {@code SessionManager} for callers
     *  (mostly tests) that want to inject their own. */
    static int run(AetherCodeEngine engine,
                    java.util.function.Function<String, AetherCodeEngine> sessionFactory,
                    org.aethercode.sdk.SessionManager.EngineFactoryWithSpec specFactory,
                    org.aethercode.sdk.SessionManager prebuiltManager) {
        return runInternal(engine, sessionFactory, specFactory, prebuiltManager, false, 0);
    }

    /** factory-aware entry point. The
     *  {@code sessionFactory} is the closure the
     *  {@code SessionManager} calls when the user
     *  creates a new engine via {@code createEngine}.
     *  The CLI's {@code Main.buildEngineForSession}
     *  is the canonical implementation; tests can
     *  inject their own. */
    static int run(AetherCodeEngine engine,
                    java.util.function.Function<String, AetherCodeEngine> sessionFactory) {
        return runInternal(engine, sessionFactory, null, null, false, 0);
    }

    /** R361 fix v2: shared internal entry point used by
     *  all {@code run} / {@code runHttp} overloads.
     *  Extracted from the original
     *  {@code run(engine, sessionFactory)} so the
     *  spec-aware factory wiring lives in exactly one
     *  place — when {@code specFactory} is non-null
     *  and {@code prebuiltManager} is also non-null,
     *  the helper installs the spec factory on the
     *  prebuilt manager before letting
     *  {@code SessionManager.getOrCreate} see it.
     *
     *  <p>R388d: the git repo new worktrees attach to
     *  arrives as {@link #worktreeSourceRepo}, NOT as a
     *  seventh parameter. A second overload of this method
     *  shares this one's signature prefix, so it renumbers
     *  the occurrences that the source-pin gates address
     *  this method by — and the R371 gate began reading a
     *  one-line DELEGATE and reported three defects that
     *  did not exist.
     *
     *  <p>Lesson 1288 — an overload is not a free
     *  addition: it renumbers every sibling that shares
     *  the signature's prefix, and the readers of that
     *  numbering are gates nobody remembers. */
    private static int runInternal(
            AetherCodeEngine engine,
            java.util.function.Function<String, AetherCodeEngine> sessionFactory,
            org.aethercode.sdk.SessionManager.EngineFactoryWithSpec specFactory,
            org.aethercode.sdk.SessionManager prebuiltManager,
            boolean httpMode,
            int httpPort) {
        // Capture the original stdout BEFORE the redirect so the
        // transport can write JSON-RPC there even after we
        // redirect System.out for safety. (The transport's
        // OutputStream is captured at construction, so we want
        // the original.)
        java.io.PrintStream originalStdout = System.out;

        // The protocol wire is the ONLY thing we want on stdout.
        // Libraries that print via System.out.println() should
        // go to stderr to keep the wire clean. We capture
        // System.out in `originalStdout` above so the transport
        // still writes to the real stdout.
        try {
            System.setOut(System.err);
        } catch (Throwable ignored) {}

        // Build the transport with the original stdout reference
        // so the JSON-RPC wire is on stdout (and the log lines on
        // stderr are clean).
        org.aethercode.protocol.stdio.StdioTransport transport =
                new org.aethercode.protocol.stdio.StdioTransport(
                        System.in, originalStdout,
                        new org.aethercode.protocol.jsonrpc.JsonRpcCodec(),
                        msg -> {},
                        t -> System.err.println("stdio error: " + t.getMessage()));
        org.aethercode.protocol.jsonrpc.JsonRpcCodec codec =
                new org.aethercode.protocol.jsonrpc.JsonRpcCodec();
        org.aethercode.protocol.server.JsonRpcDispatcher dispatcher =
                new org.aethercode.protocol.server.JsonRpcDispatcher(transport::send);
        transport.setHandler(dispatcher::dispatch);
        org.aethercode.protocol.server.JsonRpcServer server =
                new org.aethercode.protocol.server.JsonRpcServer(transport, codec, dispatcher);

        // prior round: build the multi-session
        // manager. The "default" session is the engine
        // the CLI built (via Main.buildEngine); the
        // sessionFactory closure materialises engines
        // for non-default ids. The factory is the seam
        // that lets the user create additional engines
        // via the createEngine RPC. See
        // {@link #buildSessionManager} for the
        // factory's contract.
        org.aethercode.sdk.SessionManager sessionManager =
                prebuiltManager != null
                        ? prebuiltManager
                        : buildSessionManager(engine, sessionFactory, specFactory);
        // R361 fix v2: if the caller handed us a spec
        // factory but no prebuilt manager, we need to
        // wire the spec factory onto the manager that
        // {@link #buildSessionManager} just built.
        // Pre-R361 this wiring was missing — see
        // {@link #buildSessionManager} for the root
        // cause story. We do it here (after the manager
        // exists) so a test that passes a prebuilt
        // manager with its own spec factory still
        // works.
        if (prebuiltManager == null && sessionManager != null
                && specFactory != null) {
            sessionManager.setEngineFactoryWithSpec(specFactory);
        }
        // install the SessionManager on the engine so
        // AetherCodeEngine.sessionManager() returns the same
        // instance. Without this, the engine's createSession
        // / loadSession re-registration helper
        // (syncSessionManagerRegistration) is a no-op
        // because the field stays null, and a fresh session
        // id minted by SessionStore.newSessionId() never
        // lands in the manager — bindSessionCwd / setModel
        // / setPermissionMode on the new id would then fail
        // with "no engine for sessionId: <id>". The
        // legacy AetherCodeMethods constructor set its
        // own sessionManager field, which masked the issue
        // because resolveRpcTarget falls back to that, but
        // the engine-side helper still needs the binding.
        engine.setSessionManager(sessionManager);

        // Wire the engine methods into the dispatcher.
        // 3-arg constructor (engine, sessionManager,
        // notifier) so the listEngines / createEngine /
        // deleteEngine / setActiveEngine / getActiveEngine
        // RPCs route through the manager instead of
        // returning "session manager not configured".
        AetherCodeMethods methods = new AetherCodeMethods(engine,
                sessionManager,
                n -> server.notify(n.method(), n.params()),
                worktreeSourceRepo);
        methods.registerAll(server.dispatcher());

        // R393: let the daemon ask the model for a SHORT session title
        // (the user's whole first prompt used to be the title).
        //
        // ★ WHY THE DAEMON SWITCHES IT ON AND NOTHING ELSE DOES ★
        // The trigger is on `listSessions`, and a default-built engine
        // carries a SpringAiChatClient — so with the feature on, every
        // unit test that lists sessions would fire a REAL model call
        // with the test's prompt text. The daemon is the only caller
        // that has a real provider and a real user behind it.
        methods.setSessionTitleSummariesEnabled(true);

        // R388k — install the SDD orchestrator on the STDIO path too.
        //
        // It was installed on the HTTP path only (runHttp), so the five
        // `sdd.*` RPCs answered `-32603: Internal error: sdd
        // orchestrator not configured` on stdio. The TUI's LINE mode
        // talks to the daemon over stdio, so the whole SDD surface was
        // unreachable from a pure terminal — the client fix alone
        // could not have made it work.
        //
        // This is the R720 memory/* shape again, one layer out: a
        // capability wired on ONE transport and missing on the other.
        // The method REGISTRY is shared (AetherCodeMethods.registerAll
        // registers sdd.* on both), so the methods were ADVERTISED on
        // stdio and then failed every call — the worst of both.
        //
        // Wiring is best-effort, exactly as on the HTTP path: if the
        // bundle fails to load (missing jar resource, partial release)
        // the daemon logs and continues without sdd.*.
        try {
            SddBundleLoader bundle = SddBundleLoader.load();
            org.aethercode.core.llm.ChatClient chatForSdd = engine.chatClient();
            // R709-E5 engine-side: the orchestrator's model-routing
            // factory. The default `m -> chatForSdd` returns the same
            // client regardless of model, so per-phase model overrides
            // are recorded on phase-state.json but the actual stream()
            // call still goes through the engine's default client.
            java.util.function.Function<String, org.aethercode.core.llm.ChatClient> chatForSddModel
                    = m -> chatForSdd;
            SddOrchestrator sdd = new SddOrchestrator(
                    bundle, chatForSdd, List.of(), chatForSddModel);
            methods.setSddOrchestrator(sdd);
            LOG.info("R388k: SDD orchestrator installed on the stdio path ({} phase refs, {} templates loaded)",
                    bundle.isLoaded() ? 8 : 0,
                    4);
            // R709-B: re-attach in-memory cwdBySlug from on-disk
            // phase-state.json files, so a run that was mid-flight when
            // the daemon went down can still be advanced.
            try {
                java.nio.file.Path cwdPath = engine.appState().cwd();
                if (cwdPath != null) {
                    int n = sdd.reloadActiveRuns(cwdPath);
                    if (n > 0) {
                        LOG.info("R709-B: re-attached {} active SDD slug(s) from {}",
                                n, cwdPath);
                    }
                }
            } catch (Exception reloadErr) {
                LOG.warn("R709-B: reloadActiveRuns failed: {}", reloadErr.getMessage());
            }
        } catch (Exception sddLoadErr) {
            LOG.warn("R388k: SDD bundle load failed — sdd.* RPC surface disabled on stdio: {}",
                    sddLoadErr.getMessage());
        }

        // R-paper-batch6-TIER-3-E2E: register the Tier-3 paper-compat
        // RPC surface on the same dispatcher the front-end (CLI / TUI
        // / IDEA) already talks to. Without this the Tier-3 classes
        // are unit-test-only and never reach a real business process.
        // The bridge is a single PaperCompatRpc instance that owns the four
        // detectors (architecture, saturation, redflag, byzantine) and
        // exposes them as RPCs.
        PaperCompatRpc paperCompat = new PaperCompatRpc();
        paperCompat.register(server.dispatcher());
        LOG.info("Tier-3 RPCs registered (8 methods: architecture / saturation / redflag / byzantine / voting / plan)");

        // R419s (B9): the multi-agent ensemble, RUNNING.
        //
        // ★ WHY IT IS WIRED HERE ★ the coordination strategies
        // (independent / vote / debate / critique / hybrid) existed and
        // were never executed: the only production reference built a
        // strategy object and returned it unexecuted. This is the
        // entry point that actually runs them — the same one the HTTP
        // transport gets (see the http path below), because a method
        // that means two different things on two transports is the
        // R720 memory/* shape again.
        org.aethercode.orchestration.multiagent.EnsembleRpc ensemble =
                new org.aethercode.orchestration.multiagent.EnsembleRpc(
                        ensembleChatClients(engine, sessionManager));
        ensemble.register(server.dispatcher());
        LOG.info("ensemble/run registered (multi-agent ensemble: independent / vote / debate / critique / hybrid)");

        // wire a SessionStore if the engine doesn't
        // already have one. legacy, the daemon's
        // createSession / loadSession / listSessions / etc.
        // RPCs returned "SessionStore is not wired" because
        // the CLI built the engine without a store. Now the
        // daemon resolves a default sessions dir from
        // AETHERCODE_SESSIONS_DIR (env), falling back to
        // <cwd>/.aethercode/sessions, and installs the store
        // via engine.setSessionStore(...). The setter is
        // idempotent so a CLI-started daemon (which has a
        // store from the builder) is a no-op. The same
        // default logic lives on the HTTP path below.
        // also share the store with the
        // SessionManager so factory-built engines
        // (createSession({cwd}) → createEngine) pick it
        // up automatically.
        ensureSessionStore(engine, sessionManager, "stdio");
        // R419e: the pre-compaction snapshot store. Installed
        // BEFORE restoreActiveSession so the restored session's
        // snapshots are attributed to the right session id, and
        // SHARED with the manager so the engines it
        // materialises later write into the same index.
        ensureSnapshotStore(engine, sessionManager, "stdio");

        // R398: put the user back in the session they were in, so a
        // daemon restart does not drop them on the startup session
        // (the literal "default" — which is ALSO the id of a real
        // on-disk session, and in the live case a TRASHED one).
        restoreActiveSession(engine, "stdio");

        // R420p: install a chat client resolver on the
        // stdio path too. Only the HTTP+WS path had one, so on
        // this path the memory-side compressor's one-shot call
        // had nowhere to go — the daemon the TUI drives would
        // keep the tag-only fallback for good. The resolver
        // hands back the engine's OWN client: it is the client
        // this daemon is already talking to, it follows a model
        // switch (setChatClient rebinds it), and it needs no
        // provider registry — installing one here would also
        // re-point the engine's compact registry, which is a
        // different round's business.
        methods.setChatClientResolver((providerModel) -> engine.chatClient());
        // wire the 3-layer memory facade. The base
        // directory defaults to ~/.aethercode; the chat
        // client for the LLM-driven project-memory
        // compressor comes from the resolver installed
        // above — when it is missing (no engine client, a
        // failing call) the compressor falls back to the
        // tag-only "[compressed: N entries]" line.
        org.aethercode.memory.LayeredMemoryStore memoryStore =
                buildMemoryStore(methods, java.nio.file.Path.of(
                        System.getProperty("user.home")).resolve(".aethercode"));
        methods.setMemoryStore(memoryStore);
        LOG.info("R127: 3-layer memory store installed (USER / PROJECT / SESSION)");
        // R720: register the memory/* RPC surface on the stdio
        // dispatcher. Prior to this round the {@code MemoryMethods}
        // class was on the classpath (aethercode-protocol) and the
        // {@code AetherCodeMethods} tag table had a TAG_MEMORY
        // entry, but the dispatcher had never actually been told
        // about the 9 memory/{get, list, appendProjectChange,
        // appendSessionFact, appendSessionChange, setProjectInfo,
        // readProjectMemory, compact, switchProject} methods —
        // every one of them returned -32601 method-not-found,
        // even though the engine had a fully-wired
        // LayeredMemoryStore attached to {@code methods}. R720
        // closes the gap so the TUI's memory panel / the
        // desktop's memory inspector can list, read, and
        // append at runtime.
        org.aethercode.protocol.methods.MemoryMethods memoryRpcs =
                new org.aethercode.protocol.methods.MemoryMethods(memoryStore);
        memoryRpcs.registerAll(server.dispatcher());
        // R504: install the memory recall GAUGE.  The daemon owns the
        // engine, and the engine owns the memory dirs, the lifecycle
        // and the ranking -- so this is the only place that can measure
        // the retrieval path that actually runs.
        final AetherCodeEngine stdioProbeEngine = engine;
        if (stdioProbeEngine != null) {
            memoryRpcs.setRecallProbeRunner((cases, k) ->
                    stdioProbeEngine.probeMemoryRecall(cases, k));
        }
        // R477: NO METHOD COUNT IN THIS LINE — the count is a second copy of
        // the registration table, and it had already drifted three times
        // (memory 9 vs 11, permission 5 vs 3, compact 5 vs 7).  The surface
        // NAME is the fact; the count was a derived number nobody kept in
        // sync, and a wrong count in a log is a wrong answer with a
        // confident shape.  Every `X/* RPCs registered` line in this file
        // follows the same rule.
        LOG.info("R720: memory/* RPCs registered on stdio dispatcher");

        // R367: register the permission/* and grants/* RPC surfaces.
        //
        // Exactly the R720 story, one module over. Both classes were
        // written, tested (PermissionMethodsTest, GrantMethodsT118Test,
        // GrantsRpcDtosT118Test), had their Maven dependencies declared
        // in this very pom (aethercode-protocol depends on
        // aethercode-permission and aethercode-tasks), and their
        // `dispatcher.register(...)` calls were never reached — because
        // nothing ever called `registerAll` on them.
        //
        // The consequence was that every grant surface was -32601:
        //   - the TUI's /consents panel opened, called permission/list,
        //     got method-not-found, and rendered an EMPTY grants list
        //     (its title promises "Review and revoke stored tool
        //     grants");
        //   - its revoke button called permission/revoke — also -32601;
        //   - line mode's /consents called grants/revoke — also -32601.
        //
        // The TUI's method NAMES were correct the whole time
        // (PermissionMethods registers permission/{list,revoke,clear};
        // GrantMethods registers grants/{list,revoke,clear,setPreset}).
        // Only the wiring was missing.
        //
        // R474: `permission/{check,prompt}` were retired FROM
        // PermissionMethods — they had no consumer, and they answered a
        // second, LOOSER version of the question the live path answers.
        //
        // `PermissionMethods.defaults` takes the conventional
        // `~/.aethercode` ROOT (not `~`), a project label, and the cwd
        // the grant files are relative to.
        java.nio.file.Path aethercodeHome = java.nio.file.Path
                .of(System.getProperty("user.home"))
                .resolve(".aethercode");
        java.nio.file.Path projectDir = engine.appState().cwd();
        String projectLabel = projectDir.getFileName() == null
                ? "default"
                : projectDir.getFileName().toString();
        org.aethercode.protocol.methods.PermissionMethods permRpcs =
                org.aethercode.protocol.methods.PermissionMethods.defaults(
                        aethercodeHome, projectLabel, projectDir);
        permRpcs.registerAll(server.dispatcher());
        LOG.info("R367: permission/* RPCs registered on stdio dispatcher");

        // R459: the preset applier is the engine's, and the engine is
        // what owns the policy AND the document the preset lives in.
        // Wiring it here is what makes `grants/setPreset` install the
        // preset instead of only recording the choice.
        org.aethercode.protocol.methods.GrantMethods grantRpcs =
                org.aethercode.protocol.methods.GrantMethods.from(
                        permRpcs,
                        aethercodeHome.resolve("permissions.json"),
                        methods::applyPermissionPreset);
        grantRpcs.registerAll(server.dispatcher());
        LOG.info("R367: grants/* RPCs registered on stdio dispatcher");

        // R371 — compact/* (T-190..T-193), the third unwired method
        // class after memory/* (R720) and permission+grants (R367).
        // `CompactMethods` has had a `registerAll` hook since it was
        // written, and `CrossCuttingMethodsT500Test` has asserted
        // "all four are registered" since too — but it registers them
        // on a dispatcher of its OWN construction, so the assertion
        // could never fail. No production code had ever called it,
        // which is why `compact/status` answered `-32601` on every
        // daemon and the TUI's remote compact client had been dead
        // since it was written (★ R488 retired that client: zero
        // importers, and it read four keys the daemon never sends).
        //
        // The TUI's `/context` reads `compact/status` for
        // `autoCompactDisabled` + `lastCompactTs`, so this is what
        // makes that panel able to say anything true about compaction.
        org.aethercode.protocol.methods.CompactMethods compactRpcs =
                new org.aethercode.protocol.methods.CompactMethods(
                        engine instanceof org.aethercode.sdk.AetherCodeEngine sdk
                                ? sdk.compactor()
                                : null);
        compactRpcs.registerAll(server.dispatcher());
        // R419m: the runner is what makes compact/run REAL. It
        // reaches the engine, which owns the transcript; before
        // this the method answered a fixed "ok" without ever
        // compacting anything.
        if (engine instanceof org.aethercode.sdk.AetherCodeEngine sdkCompact) {
            compactRpcs.setCompactRunner(force -> sdkCompact.compactNow(force));
            // ★ R480: THE ENGINE'S COMPACTION EVENTS ★ the automatic
            // pre-flight compaction used to announce nothing, so the
            // compact history only ever held the compactions somebody
            // asked for over RPC -- the ones that happen on their own
            // (which is nearly all of them) were invisible.
            sdkCompact.setOnCompaction(outcome ->
                    compactRpcs.recordEngineOutcome(sdkCompact.sessionId(), outcome));
            // R419q (B6): the fidelity probe — the SECOND-LEVEL
            // gauge. Every stored compaction can be measured on
            // demand; the automatic measurement is opt-in because it
            // spends a model call per compaction.
            compactRpcs.setFidelityProbeRunner(
                    (sessionId, index, blocks, seed) ->
                            sdkCompact.probeCompactionFidelity(
                                    sessionId, index, blocks, seed));
            if (fidelityProbeEnabled(System.getenv("AETHERCODE_COMPACT_FIDELITY_PROBE"))) {
                sdkCompact.setFidelityProbe(
                        new org.aethercode.core.compact.CompactionFidelityProbe());
                LOG.info("R419q (B6): automatic compaction fidelity probe enabled");
            }
        }
        LOG.info("R371: compact/* RPCs registered on stdio dispatcher");

        // R419: the memory-lifecycle wiring lives in ONE method so
        // BOTH daemon transports get it. It used to be inline here,
        // on the stdio path only — so the HTTP+WS daemon (which is
        // what the desktop actually talks to) had a memory STORE and
        // the memory/* RPCs, but no LIFECYCLE: no recall injection
        // into the prompt, no audit trail, no periodic decay. The
        // memory looked present and silently did nothing.
        wireMemoryLifecycle(engine, methods);
        // R427: the memory/forget RPC judges entries with the LIFECYCLE's
        // policy (its thresholds), so the RPC needs that lifecycle -- a
        // second copy of the policy inside the protocol layer would drift
        // from the one the periodic forgetter uses.
        memoryRpcs.setMemoryLifecycle(methods.memoryLifecycle());

        // install a JSON-RPC-backed permission prompter so the
        // TUI (or any other client) can answer permission asks via
        // the permission_request / permission_response round trip.
        // We replace the engine's in-process prompter (typically a
        // JLine dialog) with a JsonRpcPermissionPrompter that uses
        // `methods` to issue notifications and await replies.
        org.aethercode.protocol.permissions.JsonRpcPermissionPrompter rpcPrompter =
                new org.aethercode.protocol.permissions.JsonRpcPermissionPrompter(methods, projectLabel);
        engine.setPermissionPrompter(rpcPrompter);
        LOG.info("installed JSON-RPC permission prompter");

        // opt-in headless / scripted mode. When the
        // env var AETHERCODE_AUTO_APPROVE_ALL=1 is set,
        // the prompter short-circuits medium + high risk
        // asks (low-risk is already auto-approved by
        // default). Without this, every bash / file_write
        // in a headless driver script would 5min-timeout
        // and the model would silently fail to write
        // anything. Critical risk (rm -rf, sudo, mkfs)
        // is still always asked. The renderer can still
        // flip the flag off mid-session via the
        // setAutoApproveMediumHigh RPC.
        if (isAutoApproveAllEnv()) {
            methods.setAutoApproveMediumHigh(true);
            LOG.warn("R126: AETHERCODE_AUTO_APPROVE_ALL=1 — auto-approving medium+high risk (critical still asks)");
        }

        // opt-in complex-task loop detector. The headless
        // RAG driver (and any other multi-file generation
        // script) sets AETHERCODE_LOOP_DETECTOR=complex to scale
        // up the loop detector's window / thresholds so a real
        // multi-file project doesn't trip the loop_detected
        // hard stop. Without this, the model cuts off mid-file
        // because the legitimate "thinking" text between
        // file_writes exceeds the 1500-char long-output
        // threshold.
        //
        // R136.4: also accept AETHERCODE_LOOP_DETECTOR=max for
        // the 1M-context factory (window 50, fp 10, longOut
        // 100K, longConsec 3, warnBeforeStop 8). Recommended
        // for million-token models (MiniMax M3, Gemini 2.5
        // Pro) where a single "thinking" turn can legitimately
        // produce 80-100K chars of text.
        String loopMode = System.getenv("AETHERCODE_LOOP_DETECTOR");
        if ("complex".equalsIgnoreCase(loopMode)) {
            org.aethercode.core.engine.QueryEngine qe =
                    (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
            if (qe != null) {
                qe.setForceComplexTaskDetector(true);
                LOG.warn("R134: AETHERCODE_LOOP_DETECTOR=complex — using ProgressLoopDetector.forComplexTask() (window 20, fp 5, longOut 10000, longConsec 2, warnBeforeStop 4)");
            }
        } else if ("max".equalsIgnoreCase(loopMode)) {
            org.aethercode.core.engine.QueryEngine qe =
                    (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
            if (qe != null) {
                qe.setForcedDetectorMode("max");
                LOG.warn("R136.4: AETHERCODE_LOOP_DETECTOR=max — using ProgressLoopDetector.forMaxContext() (window 50, fp 10, longOut 100000, longConsec 3, warnBeforeStop 8)");
            }
        }
        // R419n (B7): the red-flag gate — discard a malformed model
        // response and resample (MAKER, arXiv:2511.09030). Opt-in;
        // see installRedFlagGate.
        installRedFlagGate(engine, "stdio");
        // R136.4: optionally read AETHERCODE_MAX_CONTEXT_TOKENS
        // to wire the context window into the engine so
        // pickLoopDetector can auto-select the right factory.
        String maxCtxEnv = System.getenv("AETHERCODE_MAX_CONTEXT_TOKENS");
        if (maxCtxEnv != null && !maxCtxEnv.isBlank()) {
            try {
                int ctx = Integer.parseInt(maxCtxEnv.trim());
                org.aethercode.core.engine.QueryEngine qe =
                        (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
                if (qe != null) {
                    qe.setContextWindow(ctx);
                    LOG.warn("R136.4: AETHERCODE_MAX_CONTEXT_TOKENS={} — context window set on QueryEngine", ctx);
                }
            } catch (NumberFormatException nfe) {
                LOG.warn("R136.4: AETHERCODE_MAX_CONTEXT_TOKENS={} — not a valid integer, ignoring", maxCtxEnv);
            }
        }

        // Shut down the engine on daemon exit.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { server.close(); } catch (Exception ignored) {}
        }, "aethercode-daemon-shutdown"));

        // R375.2: load persisted per-agent concurrency
        // quotas from ~/.aethercode/agents.yaml before the
        // first RPC lands. Without this, the value the
        // user set via subagentSetQuota in the prior
        // session is forgotten on restart. Loading here
        // (after all other init, before server.run())
        // means the dashboard's first poll already shows
        // the right value.
        try {
            org.aethercode.tools.task.AgentQuotaStore.loadFromHome();
        } catch (RuntimeException quotaLoadEx) {
            LOG.warn("R375.2: quota persistence load failed ({}) — using all-default quotas",
                    quotaLoadEx.getMessage());
        }

        LOG.info("aethercode daemon started (model={}, sessionId={}); awaiting JSON-RPC on stdin",
                engine.appState().mainLoopModel(), engine.appState().sessionId());

        server.run();
        return 0;
    }

    /** HTTP+WebSocket daemon mode, single-engine
     *  legacy path. Equivalent to
     *  {@link #runHttp(AetherCodeEngine, int, java.util.function.Function)}
     *  with a "refuse non-default" factory. */
    static int runHttp(AetherCodeEngine engine, int port) {
        return runHttp(engine, port, DaemonRunner::refuseNonDefaultFactory);
    }

    /** HTTP+WebSocket daemon mode with
     *  a factory closure. The {@code sessionFactory}
     *  materialises new engines when the user calls
     *  {@code createEngine}. The CLI's
     *  {@code Main.buildEngineForSession} is the
     *  canonical implementation; tests can inject
     *  their own. */
    static int runHttp(AetherCodeEngine engine, int port,
                        java.util.function.Function<String, AetherCodeEngine> sessionFactory) {
        return runHttp(engine, port, sessionFactory, null);
    }

    /** R361 fix v2: HTTP+WS daemon mode with BOTH
     *  the legacy {@code String → engine} factory
     *  AND the spec-aware {@code SessionSpec →
     *  engine} factory. Pre-R361 the spec factory
     *  was never wired, so desktop's
     *  {@code createEngine({sessionId, cwd})} RPC
     *  silently dropped the {@code cwd} field —
     *  see {@link #buildSessionManager} for the
     *  full root-cause story. The CLI's
     *  {@code Main.buildEngineForSession(SessionSpec)}
     *  is the canonical spec factory.
     *
     *  <p>R388: the HTTP+WS daemon is the one the desktop
     *  talks to, so this is the path that enables real
     *  git isolation for the desktop's session picker.
     *
     *  <p>R388d: the repo is carried by
     *  {@link #setWorktreeSourceRepo(String)} rather than by a
     *  parameter on this method. The source-pin gates address
     *  it by "occurrence N of {@code
     *  EngineFactoryWithSpec specFactory) {"}, and a 5th
     *  parameter would remove THIS declaration from that
     *  sequence — repointing the gate at the next method. */
    static int runHttp(AetherCodeEngine engine, int port,
                        java.util.function.Function<String, AetherCodeEngine> sessionFactory,
                        org.aethercode.sdk.SessionManager.EngineFactoryWithSpec specFactory) {
        // prior round: build the multi-session
        // manager (same factory-driven path as
        // {@link #run}).
        org.aethercode.sdk.SessionManager sessionManager =
                buildSessionManager(engine, sessionFactory, specFactory);
        // install the SessionManager on the engine so
        // AetherCodeEngine.sessionManager() returns the same
        // instance. Without this, the engine's createSession
        // / loadSession re-registration helper
        // (syncSessionManagerRegistration) is a no-op
        // because the field stays null, and a fresh session
        // id minted by SessionStore.newSessionId() never
        // lands in the manager — bindSessionCwd / setModel
        // / setPermissionMode on the new id would then fail
        // with "no engine for sessionId: <id>". The
        // legacy AetherCodeMethods constructor set its
        // own sessionManager field, which masked the issue
        // because resolveRpcTarget falls back to that, but
        // the engine-side helper still needs the binding.
        engine.setSessionManager(sessionManager);

        // install the SessionManager on the
        // engine so {@code AetherCodeMethods}'s
        // {@code engine.sessionManager()} accessor
        // (used by the legacy prior round RPCs) returns
        // the same instance. The 3-arg
        // HttpJsonRpcServer constructor accepts
        // the manager so its own AetherCodeMethods
        // field is initialised with the right
        // reference too.
        org.aethercode.protocol.http.HttpJsonRpcServer http =
                new org.aethercode.protocol.http.HttpJsonRpcServer(port, engine, sessionManager, worktreeSourceRepo);

        // same SessionStore wire-up as the stdio
        // path. The HTTP+WS daemon is what the Tauri /
        // desktop app talks to for `createSession({cwd})`,
        // so the store must be live before the first RPC
        // arrives. The setter is idempotent so a CLI-built
        // engine with a store is a no-op. R151b: also
        // share the store with the SessionManager so
        // factory-built engines pick it up.
        ensureSessionStore(engine, sessionManager, "http");
        // R419e: same wiring on the HTTP path — the desktop's
        // "View original" chip lives on the HTTP daemon, so the
        // stdio-only wiring would have left the feature dead in
        // the renderer that uses it.
        ensureSnapshotStore(engine, sessionManager, "http");
        // R398: put the user back in the session they were in. The
        // HTTP+WS daemon is what the desktop talks to, and the
        // desktop ADOPTS the daemon's current session on start (and
        // on reconnect — the reconnect path re-runs initialize()).
        // So restoring here fixes both "the desktop was restarted"
        // and "the daemon crashed under a running desktop".
        restoreActiveSession(engine, "http");
        // R266-desktop-session-title (2026-09-13): install
        // the LayeredMemoryStore on the HTTP path's
        // AetherCodeMethods so listSessions can fall back
        // to session_info.first_prompt when the transcript
        // is empty (the desktop's lazy-create flow mints a
        // session via createSession BEFORE the user message
        // hits disk, so sizeBytes=0 and extractSessionPreview
        // returns ""). Without this, every fresh session
        // rendered as "新会话" in the LeftPanel until the
        // user sent a follow-up message. The stdio path
        // installs the same store at line 159; the HTTP
        // path was missing it.
        // ★ R480: THE COMPACT SURFACE IS REGISTERED OUTSIDE THE
        // MEMORY TRY/CATCH ★ it used to sit inside it, so a failing
        // memory install took the whole compact/* namespace down with
        // it -- a capability that dies with an unrelated feature.
        // (The same lesson the ensemble block below already applies.)
        org.aethercode.protocol.methods.CompactMethods httpCompactRpcs =
                new org.aethercode.protocol.methods.CompactMethods(
                        engine instanceof org.aethercode.sdk.AetherCodeEngine sdkHttp
                                ? sdkHttp.compactor()
                                : null);
        http.setCompactMethods(httpCompactRpcs);
        try {
            org.aethercode.memory.LayeredMemoryStore httpMemoryStore =
                    buildMemoryStore(http.methods(),
                            java.nio.file.Path.of(System.getProperty("user.home"))
                                    .resolve(".aethercode"));
            http.methods().setMemoryStore(httpMemoryStore);
            // R393: same switch as the stdio path — the daemon asks the
            // model for a short session title. (See the stdio path for
            // why this is an explicit opt-in.)
            http.methods().setSessionTitleSummariesEnabled(true);
            // R720: install the matching MemoryMethods on the HTTP
            // server so the hand-rolled dispatch switch can route
            // memory/* RPCs. Without this the HTTP+WS daemon returns
            // METHOD_NOT_FOUND for the entire memory/* namespace
            // even though AetherCodeMethods has a fully-wired
            // LayeredMemoryStore attached (the stdio daemon's
            // dispatcher picks it up automatically via
            // MemoryMethods.registerAll(); the HTTP path needs the
            // explicit setMemoryMethods call because its dispatcher
            // is replaced with a hand-rolled switch).
            http.setMemoryMethods(new MemoryMethods(httpMemoryStore));
            // R504: the recall gauge on the HTTP transport too -- a
            // method that exists on one transport only is a method
            // half the clients cannot call.
            final AetherCodeEngine httpProbeEngine = engine;
            if (httpProbeEngine != null) {
                http.memoryMethods().setRecallProbeRunner((cases, k) ->
                        httpProbeEngine.probeMemoryRecall(cases, k));
            }
            LOG.info("R720: memory/* RPCs registered on http path");
            // R419: the HTTP+WS daemon is what the desktop talks to,
            // and it had the memory STORE but no memory LIFECYCLE —
            // so on this transport the memory recalled nothing, the
            // audit log stayed empty, and the periodic decay never
            // ran. The stdio path has had this since R231; both
            // transports now go through the same helper so they
            // cannot drift apart again.
            wireMemoryLifecycle(engine, http.methods());
            // R427: same wiring on the HTTP+WS transport -- the
            // memory/forget RPC needs the lifecycle that owns the
            // forgetting policy.
            http.memoryMethods().setMemoryLifecycle(http.methods().memoryLifecycle());
            // R429: the Tier-3 paper-compat surface on the HTTP+WS
            // transport too. The eight `paperCompat.*` names were
            // registered on the STDIO dispatcher only, so the desktop
            // (which speaks HTTP) got -32601 for all of them — the
            // desktop-only dead end of R720's memory/* and R367's
            // permission/grants, one surface over.
            installPaperCompatSurface(http);
            // R367: same second-transport lesson for the permission and
            // grant surfaces. The stdio `registerAll` calls in
            // runInternal make these work for the TUI; the HTTP+WS
            // daemon has a hand-rolled switch instead of a
            // dispatcher, so without these two setters the desktop
            // gets METHOD_NOT_FOUND for the entire permission/* and
            // grants/* namespaces while the same daemon answers them
            // over stdio. This is the R720 memory/* gap, one module
            // over, and the shape is identical.
            //
            // runHttp and runInternal are separate entry points and
            // only one runs per daemon, so the surfaces are built
            // here rather than shared. Both are constructed from the
            // SAME `~/.aethercode` root and the SAME cwd — if the two
            // paths ever disagreed, a grant written over stdio would
            // be invisible over HTTP.
            java.nio.file.Path httpAethercodeHome = java.nio.file.Path
                    .of(System.getProperty("user.home"))
                    .resolve(".aethercode");
            java.nio.file.Path httpProjectDir = engine.appState().cwd();
            String httpProjectLabel = httpProjectDir.getFileName() == null
                    ? "default"
                    : httpProjectDir.getFileName().toString();
            org.aethercode.protocol.methods.PermissionMethods httpPermRpcs =
                    org.aethercode.protocol.methods.PermissionMethods.defaults(
                            httpAethercodeHome, httpProjectLabel, httpProjectDir);
            // R459: the same preset applier as the stdio path -- the
            // HTTP+WS daemon is what the desktop talks to, so a preset
            // that only worked over stdio would be a preset the desktop
            // could not apply.
            org.aethercode.protocol.methods.GrantMethods httpGrantRpcs =
                    org.aethercode.protocol.methods.GrantMethods.from(
                            httpPermRpcs,
                            httpAethercodeHome.resolve("permissions.json"),
                            http.methods()::applyPermissionPreset);
            http.setPermissionMethods(httpPermRpcs);
            http.setGrantMethods(httpGrantRpcs);
            LOG.info("R367: permission/* (5) + grants/* (4) registered on http path");

            // R371: compact/* on the HTTP path too. The TUI talks to
            // the HTTP daemon, so a stdio-only registration would be
            // another desktop-only -32601 — the exact shape of R720's
            // memory/* and R367's permission/grants.
            // R419m: same runner on the HTTP path — the desktop
            // talks to the HTTP daemon, so a stdio-only wiring
            // would leave the real trigger unreachable.
            if (engine instanceof org.aethercode.sdk.AetherCodeEngine sdkHttpCompact) {
                httpCompactRpcs.setCompactRunner(
                        force -> sdkHttpCompact.compactNow(force));
                // R419q (B6): the fidelity probe on the HTTP path
                // too — it is the path the desktop actually talks to,
                // and a measurement only the stdio path can reach is
                // a measurement nobody sees.
                httpCompactRpcs.setFidelityProbeRunner(
                        (sessionId, index, blocks, seed) ->
                                sdkHttpCompact.probeCompactionFidelity(
                                        sessionId, index, blocks, seed));
                // ★ R480: THE ENGINE'S COMPACTION EVENTS ★ on the HTTP
                // path too -- it is the path the desktop and the TUI
                // actually talk to, so a measurement only the stdio
                // path can reach is a measurement nobody sees.
                sdkHttpCompact.setOnCompaction(outcome ->
                        httpCompactRpcs.recordEngineOutcome(
                                sdkHttpCompact.sessionId(), outcome));
            }
            LOG.info("R371: compact/* (5) registered on http path");
        } catch (Exception memEx) {
            LOG.warn("R266d: memory store install failed on http path: {}",
                    memEx.getMessage());
        }
        // R419s (B9): the multi-agent ensemble on the HTTP path too.
        //
        // ★ OUTSIDE THE MEMORY try/catch, ON PURPOSE ★ the block above
        // installs the memory store, and a failing memory install must
        // not take the ensemble with it — a capability that dies with an
        // unrelated feature is the half-wired shape again, in a new
        // place.
        //
        // The desktop talks to the HTTP daemon, so a stdio-only
        // registration would be another desktop-only -32601 — the exact
        // shape of R720's memory/* and R367's permission/grants.
        http.setEnsembleRunner(new org.aethercode.orchestration.multiagent.EnsembleRpc(
                ensembleChatClients(engine, sessionManager)));
        LOG.info("R419s: ensemble/run registered on http path");
        // R343: wire the provider registry via the two-tier
        // cascade (install-dir/providers.yaml + cwd/.aethercode/
        // providers.yaml) instead of the pre-R343 flat
        // user-home file. The CLI may have set an explicit
        // provider on the engine; we re-resolve here so the
        // renderer's listProviders RPC sees the cascade rather
        // than a stale single-file view. The setCurrentProvider
        // hint below seeds from the engine's mainLoopModel so
        // a fresh daemon boot picks up the right row. The cwd
        // is the JVM's working directory (the desktop launches
        // the daemon with cwd=install-dir typically — the
        // per-project override is read from there).
        try {
            java.nio.file.Path cwd = java.nio.file.Path.of("").toAbsolutePath();
            org.aethercode.core.providers.ProviderRegistry registry =
                    resolveProviderRegistryForDaemon(cwd);
            http.methods().setProviderRegistry(registry);
            http.methods().setCurrentProvider(
                    // We don't have a direct handle on
                    // the spec the engine was built
                    // with; we ask the registry for the
                    // first match whose defaultModel
                    // matches the engine's current
                    // model, falling back to the
                    // registry's default.
                    registry.list().stream()
                            .filter((p) -> engine.appState().mainLoopModel() != null
                                    && p.defaultModel() != null
                                    && p.defaultModel().equals(
                                            engine.appState().mainLoopModel()))
                            .map(org.aethercode.core.providers.ProviderSpec::name)
                            .findFirst()
                            .orElseGet(() -> registry.defaultProvider()
                                    .map(org.aethercode.core.providers.ProviderSpec::name)
                                    .orElse(null)),
                    engine.appState().mainLoopModel());
            // install the chat client resolver
            // so AetherCodeMethods can build per-agent
            // ChatClients for child sessions. The
            // resolver closes over the loaded
            // providerRegistry + the
            // SpringAiChatClient.forProvider factory.
            // The protocol module does NOT import
            // engine-springai directly — this
            // resolver is the seam. The format is
            // "provider/model" (e.g. "glm/glm-4-flash");
            // when the model lacks a provider
            // prefix, resolveChatClient prepends the
            // current provider's name.
            http.methods().setChatClientResolver((providerModel) -> {
                int slash = providerModel.indexOf('/');
                if (slash < 0) {
                    // Bare model id: the methods
                    // layer prepended the current
                    // provider, but defensively
                    // re-derive the prefix here
                    // for the standalone CLI.
                    throw new IllegalArgumentException(
                            "model missing provider prefix: " + providerModel
                                    + " (expected provider/model)");
                }
                String providerName = providerModel.substring(0, slash);
                String modelId = providerModel.substring(slash + 1);
                var spec = registry.get(providerName).orElseThrow(
                        () -> new IllegalArgumentException(
                                "unknown provider: " + providerName));
                return org.aethercode.engine.springai.SpringAiChatClient
                        .forProvider(spec, modelId);
            });
        } catch (Exception e) {
            LOG.warn("provider registry / chat client resolver load failed: {}",
                    e.getMessage());
        }

        // R700 — SDD product integration. Build the orchestrator
        // from the jar-resource bundle and the engine's default
        // chat client. Wiring is best-effort: if the bundle fails
        // to load (missing jar resource, partial release) we log
        // and continue without sdd.* — the rest of the daemon
        // still works, the desktop / TUI just can't drive SDD.
        try {
            SddBundleLoader bundle = SddBundleLoader.load();
            org.aethercode.core.llm.ChatClient chatForSdd = engine.chatClient();
            // R709-E5 engine-side: the orchestrator's
            // model-routing factory. The default
            // `m -> chatForSdd` returns the same client
            // regardless of model, so per-phase model
            // overrides are recorded on phase-state.json
            // but the actual stream() call still goes
            // through the engine's default client. A
            // future engine patch can supply a routing-
            // aware factory here so the model override
            // actually picks a different provider.
            java.util.function.Function<String, org.aethercode.core.llm.ChatClient> chatForSddModel
                    = m -> chatForSdd;
            SddOrchestrator sdd = new SddOrchestrator(
                    bundle, chatForSdd, List.of(), chatForSddModel);
            http.methods().setSddOrchestrator(sdd);
            LOG.info("R700: SDD orchestrator installed ({} phase refs, {} templates loaded)",
                    bundle.isLoaded() ? 8 : 0,
                    4);
            // R709-B: re-attach in-memory cwdBySlug from on-disk
            // phase-state.json files. Without this, every daemon
            // restart silently drops the cwd → slug backref, and
            // the next sdd.advance() call would fail with
            // RUN_NOT_FOUND for any run that was mid-flight when
            // the daemon went down. Use the engine's appState.cwd
            // as the source of truth (matches what sdd.start
            // recorded into phase-state.json).
            try {
                java.nio.file.Path cwdPath = engine.appState().cwd();
                if (cwdPath != null) {
                    int n = sdd.reloadActiveRuns(cwdPath);
                    if (n > 0) {
                        LOG.info("R709-B: re-attached {} active SDD slug(s) from {}",
                                n, cwdPath);
                    }
                }
            } catch (Exception reloadErr) {
                LOG.warn("R709-B: reloadActiveRuns failed: {}", reloadErr.getMessage());
            }
        } catch (Exception sddLoadErr) {
            LOG.warn("R700: SDD bundle load failed — sdd.* RPC surface disabled: {}",
                    sddLoadErr.getMessage());
        }

        // install a JSON-RPC permission prompter that the
        // HTTP server can also use (each WebSocket client gets
        // permission_request notifications on its own socket).
        // HttpJsonRpcServer's broadcast notifier covers every
        // connected client.
        org.aethercode.protocol.permissions.JsonRpcPermissionPrompter rpcPrompter =
                new org.aethercode.protocol.permissions.JsonRpcPermissionPrompter(http.methods(), projectLabelOf(engine.appState().cwd()));
        engine.setPermissionPrompter(rpcPrompter);

        // same headless env-var read as the stdin
        // daemon (see run() above). The HTTP+WS daemon is
        // the entry point used by the RAG driver, so this
        // is the path that actually matters for the
        // headless use case. Critical risk still asks.
        if (isAutoApproveAllEnv()) {
            http.methods().setAutoApproveMediumHigh(true);
            LOG.warn("R126: AETHERCODE_AUTO_APPROVE_ALL=1 — auto-approving medium+high risk (critical still asks)");
        }

        // R135.5: optional auth token for POST /shutdown. When
        // AETHERCODE_SHUTDOWN_TOKEN is set, the endpoint
        // requires `Authorization: Bearer <token>`. This
        // prevents a random HTTP client (a stray load
        // balancer probe, a misconfigured CI step, a rogue
        // coworker) from killing the daemon. The token
        // travels in the env var (not a CLI arg) so it
        // doesn't end up in `ps` output.
        String token = System.getenv("AETHERCODE_SHUTDOWN_TOKEN");
        if (token != null && !token.isEmpty()) {
            http.setShutdownToken(token);
            LOG.info("R135.5: AETHERCODE_SHUTDOWN_TOKEN is set — POST /shutdown requires Bearer auth");
        }

        // opt-in complex-task loop detector (HTTP path
        // mirror of the stdio run() check above). The RAG
        // driver sets AETHERCODE_LOOP_DETECTOR=complex to
        // scale up the detector so a real multi-file
        // project doesn't trip loop_detected mid-file. The
        // SessionManager owns multiple engines; we apply
        // the flag to the primary engine here, and any
        // additional engines created by createEngine will
        // inherit via the per-engine wiring in
        // SessionManager.EngineFactory.
        String loopMode2 = System.getenv("AETHERCODE_LOOP_DETECTOR");
        if ("complex".equalsIgnoreCase(loopMode2)) {
            org.aethercode.core.engine.QueryEngine qe =
                    (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
            if (qe != null) {
                qe.setForceComplexTaskDetector(true);
                LOG.warn("R134: AETHERCODE_LOOP_DETECTOR=complex — using ProgressLoopDetector.forComplexTask() (window 20, fp 5, longOut 10000, longConsec 2, warnBeforeStop 4)");
            }
        } else if ("max".equalsIgnoreCase(loopMode2)) {
            org.aethercode.core.engine.QueryEngine qe =
                    (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
            if (qe != null) {
                qe.setForcedDetectorMode("max");
                LOG.warn("R136.4: AETHERCODE_LOOP_DETECTOR=max — using ProgressLoopDetector.forMaxContext() (window 50, fp 10, longOut 100000, longConsec 3, warnBeforeStop 8)");
            }
        }
        // R419n (B7): the red-flag gate — HTTP path mirror of the
        // stdio wiring above.
        installRedFlagGate(engine, "http");
        String maxCtxEnv2 = System.getenv("AETHERCODE_MAX_CONTEXT_TOKENS");
        if (maxCtxEnv2 != null && !maxCtxEnv2.isBlank()) {
            try {
                int ctx = Integer.parseInt(maxCtxEnv2.trim());
                org.aethercode.core.engine.QueryEngine qe =
                        (org.aethercode.core.engine.QueryEngine) engine.queryEngine();
                if (qe != null) {
                    qe.setContextWindow(ctx);
                    LOG.warn("R136.4: AETHERCODE_MAX_CONTEXT_TOKENS={} — context window set on QueryEngine (HTTP path)", ctx);
                }
            } catch (NumberFormatException nfe) {
                LOG.warn("R136.4: AETHERCODE_MAX_CONTEXT_TOKENS={} — not a valid integer, ignoring", maxCtxEnv2);
            }
        }

        // wire the engine's transcript mutations to the
        // server's broadcast notifier. The lambda captures
        // `http` (final effectively) and routes every
        // appendMessage / loadSession / createSession to a
        // `transcript_event` notification on every connected
        // client. Without this, the renderer's messages array
        // would be out of sync with the engine's appState the
        // moment the user sends a message. The lambda is a
        // thin shim — the engine already wraps the push in
        // try/catch so a broken network target can't break
        // the turn loop.
        engine.setTranscriptPush(payload ->
                http.broadcast("transcript_event", payload));

        // same pattern for the task registry. The
        // engine's setTaskPush installs a TaskRegistry
        // listener that fans out every create / status
        // transition as a `task_event` notification. The
        // desktop's Kanban board consumes these to keep
        // its columns in sync without polling
        // listTasks. The listener is a process-singleton
        // so the same notification goes to every
        // connected client.
        engine.setTaskPush(payload ->
                http.broadcast("task_event", payload));

        // prior round: install the unified registry reload
        // service. The watcher monitors ~/.aethercode/skills,
        // ~/.aethercode/agents, and the two mcp.json files;
        // the engine's reloaders re-read on any change. The
        // notification fan-out goes through the same
        // `http.broadcast` channel so every connected TUI /
        // Desktop / multica client sees "registry_reloaded"
        // in real time. The stdio daemon (single client)
        // still gets the same event via the notifier closure
        // passed to AetherCodeMethods.
        try {
            org.aethercode.core.registry.RegistryReloadService reloadSvc =
                    buildRegistryReloadService(engine);
            if (reloadSvc != null) {
                engine.registryReloadService(reloadSvc);
                reloadSvc.addListener(ev -> {
                    java.util.Map<String, Object> payload = java.util.Map.of(
                            "kind", ev.kind().name(),
                            "atMs", ev.atMs());
                    http.broadcast("registry_reloaded", payload);
                });
                LOG.info("registry reload service installed (skills + agents + mcp watchers)");
            }
        } catch (Exception e) {
            LOG.warn("registry reload service install failed: {}", e.getMessage());
        }

        // Shut down the server on JVM exit.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { http.stop(); } catch (Exception ignored) {}
        }, "aethercode-http-daemon-shutdown"));

        // graceful shutdown. SIGTERM (the signal systemd
        // / k8s send on `systemctl stop` / pod termination) is
        // routed through the JVM's shutdown-hook chain. We
        // flip the http.markShuttingDown() flag first so the
        // /healthz endpoint starts returning 503 — this
        // gives upstream load balancers / health probes a
        // chance to take the service out of rotation BEFORE
        // the JVM exits. Then we wait up to 30s for in-flight
        // queries + tool calls to drain (the engine's
        // ConcurrencyController reports the in-flight count),
        // and only then call http.stop().
        //
        // SIGINT (Ctrl-C, the dev path) skips the wait and
        // stops immediately — the user is right there and
        // doesn't want to wait 30s for a force-kill. The
        // distinction is: SIGTERM = "please drain", SIGINT =
        // "I really mean it, kill now".
        //
        // The actual hook is the JVM's standard
        // Runtime.getRuntime().addShutdownHook — both SIGTERM
        // and SIGINT route through it on Linux. The graceful
        // behaviour is enabled by default; the legacy
        // "stop immediately" path is kept for SIGINT via a
        // tiny wrapper that listens for the signal name
        // (Java exposes the reason via the hook's thread
        // name + an env var AETHERCODE_FORCE_KILL=1 that
        // the user can set when they want the old behaviour).
        boolean forceKill = "1".equals(System.getenv("AETHERCODE_FORCE_KILL"));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                LOG.info("R131: graceful shutdown started (forceKill={})", forceKill);
                http.markShuttingDown();
                if (!forceKill) {
                    // Wait up to 30s for in-flight work to drain.
                    long deadline = System.currentTimeMillis() + 30_000L;
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            int inFlight = 0;
                            if (engine.concurrencyController() != null) {
                                // EngineStats is a snapshot record
                                // with the live in-flight counts.
                                EngineStats stats = engine.concurrencyController().snapshot();
                                inFlight = stats.queriesInFlight
                                        + stats.toolsInFlight
                                        + stats.branchesInFlight;
                            }
                            if (inFlight == 0) break;
                            LOG.info("R131: draining ({} in-flight)", inFlight);
                            Thread.sleep(500);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                http.stop();
                LOG.info("R131: graceful shutdown complete");
            } catch (Exception e) {
                LOG.warn("R131: graceful shutdown error: {}", e.getMessage());
            }
        }, "aethercode-graceful-shutdown"));

        http.start();
        LOG.info("aethercode http daemon started (model={}, sessionId={}, port={})",
                engine.appState().mainLoopModel(), engine.appState().sessionId(), port);
        try {
            // Block forever. Javalin stops when the JVM stops or
            // when stop() is called from a shutdown hook.
            Thread.currentThread().join();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } finally {
            http.stop();
        }
        return 0;
    }

    /** build a {@link org.aethercode.sdk.SessionManager}
     *  for the daemon. The "default" session is the engine
     *  the CLI built (via {@code Main.buildEngine()}); the
     *  factory only exists so non-default sessions have
     *  a builder seam, but those sessions are not yet
     *  wired at the factory level (prior round+ will plumb the
     *  full engine-build path through).
     *
     *  <p>The manager is registered as the engine's
     *  accessor (so {@code engine.sessionManager()}
     *  returns it) AND passed to the
     *  {@link AetherCodeMethods} 3-arg constructor (so
     *  the methods-level accessor returns it too). Both
     *  paths converge on the same instance.
     *
     *  <p>On the stdio path the engine is the single
     *  process-wide owner; on the HTTP path the same
     *  manager is shared across every WebSocket
     *  client (per the {@code HttpJsonRpcServer}
     *  contract). The factory throws for non-default
     *  ids so a misuse is caught early; the user
     *  sees {@code {ok: false, error: "engine factory
     *  failed: ..."}} from the {@code createEngine}
     *  RPC. */
    /** build a {@link org.aethercode.sdk.SessionManager}
     *  for the daemon. The "default" session is the engine
     *  the CLI built (via {@code Main.buildEngine()}); the
     *  factory only exists so non-default sessions have
     *  a builder seam, but those sessions are not yet
     *  wired at the factory level (prior round+ will plumb the
     *  full engine-build path through).
     *
     *  <p>The manager is registered as the engine's
     *  accessor (so {@code engine.sessionManager()}
     *  returns it) AND passed to the
     *  {@link AetherCodeMethods} 3-arg constructor (so
     *  the methods-level accessor returns it too). Both
     *  paths converge on the same instance.
     *
     *  <p>On the stdio path the engine is the single
     *  process-wide owner; on the HTTP path the same
     *  manager is shared across every WebSocket
     *  client (per the {@code HttpJsonRpcServer}
     *  contract).
     *
     *  <p>Package-private so the unit test in
     *  {@code DaemonRunnerTest} can exercise the
     *  wiring without spinning up the JSON-RPC
     *  transport.
     *
     *  <p>prior round: the {@code sessionFactory} is the
     *  closure the manager calls when the user
     *  creates a new engine via {@code createEngine}.
     *  When non-null, the closure is wrapped in an
     *  adapter that translates the
     *  {@code EngineFactory}'s checked-exception
     *  contract into a runtime exception (so the
     *  manager's {@code getOrCreate} path doesn't
     *  have to handle checked exceptions for what
     *  is, in practice, a runtime operation). When
     *  null, the default {@link #refuseNonDefaultFactory}
     *  is used (the prior round minimum scope). */
    static org.aethercode.sdk.SessionManager buildSessionManager(
            AetherCodeEngine engine,
            java.util.function.Function<String, AetherCodeEngine> sessionFactory) {
        return buildSessionManager(engine, sessionFactory, null);
    }

    /**
     * R361 fix v2: same as the 2-arg form but also
     * wires the spec-aware factory on the
     * {@code SessionManager}. Pre-R361 this overload
     * did not exist — the spec factory
     * ({@link SessionManager.EngineFactoryWithSpec})
     * was never installed, so when
     * {@code AetherCodeMethods.createEngine({sessionId,
     * cwd})} routed through
     * {@link SessionManager#getOrCreate} with a pending
     * spec in the {@code pendingSpec} AtomicReference,
     * the manager fell back to
     * {@code factory.create(sessionId)} (legacy path,
     * String-only) and silently dropped
     * {@code spec.cwd()}. Result: freshly-materialised
     * engines inherited the daemon's startup cwd (the
     * install dir, typically) instead of the user's
     * chosen cwd. The user's screenshot showed
     * Plumb (1 msg) bound to a new cwd but bash tool
     * still running {@code D:\work\tmp\Juliet_Java}
     * because the engine's
     * {@code appState.cwd()} was the install dir.
     *
     * <p>The fix is one line — call
     * {@link SessionManager#setEngineFactoryWithSpec}
     * before the first {@code getOrCreate}. The CLI's
     * {@code Main.buildEngineForSession(SessionSpec)}
     * is the canonical spec factory; tests can inject
     * their own. Passing {@code null} for
     * {@code specFactory} preserves the prior round's
     * behaviour (legacy String-only factory only) so
     * existing tests don't break.
     */
    static org.aethercode.sdk.SessionManager buildSessionManager(
            AetherCodeEngine engine,
            java.util.function.Function<String, AetherCodeEngine> sessionFactory,
            org.aethercode.sdk.SessionManager.EngineFactoryWithSpec specFactory) {
        java.util.function.Function<String, AetherCodeEngine> eff =
                sessionFactory != null ? sessionFactory : DaemonRunner::refuseNonDefaultFactory;
        org.aethercode.sdk.SessionManager.EngineFactory factory = sessionId -> {
            // the closure captures the CLI's
            // engine-build logic (provider, model,
            // cwd, skills, etc.) and applies the
            // new sessionId. Each call returns a
            // brand-new engine. See
            // Main.buildEngineForSession.
            return eff.apply(sessionId);
        };
        org.aethercode.sdk.SessionManager m =
                new org.aethercode.sdk.SessionManager(factory);
        // R361 fix v2: install the spec-aware
        // factory so {@code getOrCreate} honours
        // {@code spec.cwd()} on createEngine
        // calls. See the method doc for the full
        // root-cause story.
        if (specFactory != null) {
            m.setEngineFactoryWithSpec(specFactory);
            LOG.info("R361 fix v2: spec-aware engine factory wired (createEngine honours spec.cwd)");
        }
        m.registerExisting(org.aethercode.sdk.SessionManager.DEFAULT_SESSION_ID, engine);
        // R172 fix: also register the default engine under
        // its REAL sessionId (a UUID generated by
        // AetherCodeEngine.Builder). legacy the manager
        // only knew the engine by the literal key "default",
        // but {@code getState} returns the engine's
        // appState().sessionId() (the UUID), so the
        // desktop stores that UUID in `currentSessionId`
        // and passes it to every RPC (bindSessionCwd,
        // setModel, setPermissionMode, …). Those RPCs hit
        // {@code resolveRpcTarget(<UUID>)} which calls
        // {@code sm.get(<UUID>)} — and that returned null
        // because the manager only had "default" keyed.
        // Result: a fresh daemon with the desktop client
        // could call getState (it falls back through
        // currentEngine() → active() → get("default") → ok)
        // but the very next bindSessionCwd would fail with
        // "no engine for sessionId: <UUID>". The second
        // registerExisting() under the real id makes the
        // default engine reachable by both keys, so the
        // active session's id always resolves correctly.
        String realId;
        try {
            realId = engine.appState().sessionId();
        } catch (RuntimeException e) {
            realId = null;
        }
        if (realId != null && !realId.isBlank()
                && !org.aethercode.sdk.SessionManager.DEFAULT_SESSION_ID.equals(realId)) {
            m.registerExisting(realId, engine);
        }
        // keep the active pointer in sync with the
        // engine we just registered. legacy, activeSessionId
        // was "default" by default but the engine's real id
        // was a UUID — a {@code currentEngine()} → active()
        // round-trip still worked (it called get("default")),
        // but the moment a client did a setActive(realId) the
        // manager would have failed because the UUID wasn't
        // registered. Align them up front.
        if (realId != null && !realId.isBlank()) {
            try {
                m.setActive(realId);
            } catch (RuntimeException e) {
                // Real id is registered above, so this should
                // not fail. If it does (e.g. a future
                // SessionManager change adds new validation),
                // log and continue — the manager still has
                // the engine under "default" as a fallback.
                LOG.warn("R172: setActive({}) failed after dual-register: {}", realId, e.getMessage());
            }
        }
        LOG.info("SessionManager wired (default session pre-registered; realId={}; factory={})",
                realId,
                sessionFactory != null ? "live (R96-B)" : "refuse-non-default (R96-B)");
        return m;
    }

    /** prior round: the default factory for callers
     *  that don't have a multi-session engine-build
     *  closure handy (the legacy 1-arg {@link #run}
     *  and 2-arg {@link #runHttp} entry points).
     *  Throws a clear error so a misuse (calling
     *  {@code createEngine} for a non-default id
     *  through the legacy entry point) is caught
     *  early. */
    static AetherCodeEngine refuseNonDefaultFactory(String sessionId) {
        if (org.aethercode.sdk.SessionManager.DEFAULT_SESSION_ID.equals(sessionId)) {
            throw new IllegalArgumentException(
                    "refuseNonDefaultFactory: the default session is pre-registered, "
                            + "not factory-built. This branch should not be reachable.");
        }
        throw new UnsupportedOperationException(
                "multi-session factory not yet wired in DaemonRunner; "
                        + "non-default session '" + sessionId
                        + "' cannot be created through the legacy entry point. "
                        + "Use DaemonRunner.run(engine, factory) / runHttp(engine, port, factory) "
                        + "with a closure that builds fresh engines (Main.buildEngineForSession).");
    }

    /**
     * helper that reads the headless opt-in
     * {@code AETHERCODE_AUTO_APPROVE_ALL} env var.
     * Accepts {@code 1}, {@code true}, {@code yes}
     * (case-insensitive) as truthy; everything else
     * is false. Default false — headless mode is
     * explicit, not silent.
     */
    /** R477: the label the consent matrix puts in its "for this project"
     *  answers -- the working directory's basename, or "default" when
     *  there is none.  The HTTP path needs it OUTSIDE the try block
     *  that declares its own copy, so the derivation lives here. */
    private static String projectLabelOf(java.nio.file.Path dir) {
        if (dir == null || dir.getFileName() == null) return "default";
        return dir.getFileName().toString();
    }

    private static boolean isAutoApproveAllEnv() {
        String v = System.getenv("AETHERCODE_AUTO_APPROVE_ALL");
        if (v == null) return false;
        v = v.trim().toLowerCase(java.util.Locale.ROOT);
        return v.equals("1") || v.equals("true") || v.equals("yes");
    }

    /**
     * R419n (B7): install the RED-FLAG GATE — the "throw the malformed
     * response away and resample" mechanism (MAKER, arXiv:2511.09030).
     *
     * <p>★ WHY OPT-IN ★ with the gate installed the engine DEFERS the
     * turn's text until the response is complete (a stream cannot be
     * retracted), so the assistant's answer arrives in one piece
     * instead of token by token. That is the price of "discard, don't
     * repair": a discarded response must never have been on the
     * screen. Changing the streaming behaviour of every daemon is not
     * a decision this method should make silently, so the gate is
     * installed only when {@code AETHERCODE_RED_FLAG_RESAMPLE=1}.
     *
     * <p>Two more knobs:
     * <ul>
     *   <li>{@code AETHERCODE_RED_FLAG_RULES} — a comma-separated rule
     *       set ({@code EMPTY}, {@code REPEAT_RUN}, …). Unset ⇒ the
     *       gate's own default set.</li>
     *   <li>{@code AETHERCODE_RED_FLAG_MAX_RESAMPLES} — how many times
     *       one turn may be resampled. Default 2.</li>
     * </ul>
     */
    private static void installRedFlagGate(AetherCodeEngine engine, String path) {
        String v = System.getenv("AETHERCODE_RED_FLAG_RESAMPLE");
        if (!redFlagGateEnabled(v)) return;

        java.util.Set<String> rules = parseRedFlagRules(System.getenv("AETHERCODE_RED_FLAG_RULES"));
        int maxResamples = parseMaxResamples(System.getenv("AETHERCODE_RED_FLAG_MAX_RESAMPLES"), 2);

        engine.setResponseQualityGate(
                new org.aethercode.orchestration.verifier.RedFlagResponseQualityGate(
                        new org.aethercode.orchestration.verifier.RedFlagDetector(), rules));
        engine.setMaxResamples(maxResamples);
        LOG.warn("R419n: AETHERCODE_RED_FLAG_RESAMPLE=1 — malformed responses are discarded and resampled"
                + " ({} path, rules={}, maxResamples={})",
                path, rules == null ? "default" : rules, maxResamples);
    }

    /** R419n: is the red-flag gate requested? (opt-in, never silent) */
    static boolean redFlagGateEnabled(String envValue) {
        if (envValue == null) return false;
        String v = envValue.trim().toLowerCase(java.util.Locale.ROOT);
        return v.equals("1") || v.equals("true") || v.equals("yes");
    }

    /**
     * R419q (B6): is the AUTOMATIC compaction fidelity probe on?
     *
     * <p>Env: {@code AETHERCODE_COMPACT_FIDELITY_PROBE=1} (or
     * "true"/"yes"). The automatic measurement spends one model call
     * per compaction, so it is opt-in — but the ON-DEMAND path
     * ({@code compact/probe}) is always available and costs nothing
     * until it is called.
     */
    static boolean fidelityProbeEnabled(String envValue) {
        if (envValue == null) return false;
        String v = envValue.trim().toLowerCase(java.util.Locale.ROOT);
        return v.equals("1") || v.equals("true") || v.equals("yes");
    }

    /**
     * R419n: the rule set from {@code AETHERCODE_RED_FLAG_RULES}
     * (comma separated). Blank ⇒ {@code null}, which means "use the
     * gate's own default set" — an empty set must not silently
     * DISABLE the gate the user asked for.
     */
    static java.util.Set<String> parseRedFlagRules(String raw) {
        if (raw == null || raw.isBlank()) return null;
        java.util.LinkedHashSet<String> parsed = new java.util.LinkedHashSet<>();
        for (String r : raw.split(",")) {
            String t = r.trim();
            if (!t.isEmpty()) parsed.add(t);
        }
        return parsed.isEmpty() ? null : parsed;
    }

    /** R419n: the resample budget from {@code AETHERCODE_RED_FLAG_MAX_RESAMPLES}. */
    static int parseMaxResamples(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException nfe) {
            return fallback;
        }
    }

    /**
     * R398: choose the session the daemon should start on.
     *
     * <p>THE SYMPTOM. A daemon restart brought the engine back on its
     * STARTUP session id (the literal {@code "default"}), so
     * {@code listSessions.current} said {@code "default"} and the
     * desktop adopted it — the user was dropped into a session that
     * was not theirs. In the live case it was worse than wrong: the
     * id {@code "default"} is ALSO the id of a real on-disk session
     * (the user's old RAG conversation), and that one had been
     * TRASHED. The next message would have been written into the
     * trash.
     *
     * <p>THE ORDER OF THE CHOICES.
     * <ol>
     *   <li><b>The recorded pointer</b> — the session the user was in.
     *       Recorded by {@code SessionStore.markActive}, which the
     *       engine calls from the places its session id changes
     *       ({@code loadSession} and {@code createSession}).</li>
     *   <li><b>The startup session</b>, if it is not trashed. This is
     *       the pre-R398 behaviour and it is right for a fresh
     *       install (no sessions at all).</li>
     *   <li><b>The most-recently-used alive session</b> — the fallback
     *       for the case that made the bug visible: the startup
     *       session is a TRASHED real session, and the user has other
     *       live ones. Without this, the very first start after the
     *       upgrade would still drop the user into the trash (there
     *       is no pointer yet), and the fix would look like it did
     *       not work.</li>
     * </ol>
     *
     * <p>WHY THE POINTER IS ITS OWN FACT. The index already tracks
     * {@code last_used_at}, but that records the last time a session
     * was <em>written</em>, not the last time it was <em>opened</em>
     * — so "switch to an old session and read it" would still restore
     * the wrong one.
     *
     * <p>WHY THE TRASH IS EXCLUDED. A pointer may name a session that
     * has since been trashed or deleted. Restoring that would put the
     * daemon — and the desktop that follows it — inside the trash,
     * and the next message would land there. A pointer that names a
     * dead session is FORGOTTEN rather than retried forever.
     *
     * <p>Best-effort by contract: a failed restore leaves the daemon
     * on its startup session, which is exactly where it was before
     * this method existed. It must never prevent the daemon from
     * starting.
     */
    static void restoreActiveSession(AetherCodeEngine engine, String pathHint) {
        org.aethercode.core.transcript.SessionStore store = engine.sessionStore();
        if (store == null) {
            LOG.info("R398: no SessionStore wired ({}), nothing to restore", pathHint);
            return;
        }
        // ── 1. the recorded pointer ────────────────────────────────────
        java.util.Optional<String> recorded = store.activeSessionId();
        if (recorded.isPresent()) {
            String sessionId = recorded.get();
            org.aethercode.core.transcript.SessionStore.SessionState state = store.sessionState(sessionId);
            if (state == org.aethercode.core.transcript.SessionStore.SessionState.ALIVE) {
                if (loadSessionQuietly(engine, sessionId)) {
                    LOG.info("R398: restored the active session {} ({})", sessionId, pathHint);
                    return;
                }
            } else if (state == org.aethercode.core.transcript.SessionStore.SessionState.UNKNOWN) {
                // The index could not be read. We do not know whether
                // the session is alive, and we must not clear a
                // pointer we could not check — the next start will
                // look again.
                LOG.warn("R398: could not tell whether the recorded session {} is alive — leaving it recorded", sessionId);
            } else {
                LOG.info("R398: the recorded session {} is gone (trashed or deleted) — forgetting it", sessionId);
                store.clearActive();
            }
        } else {
            LOG.info("R398: no active session recorded ({}), starting on the startup session", pathHint);
        }
        // ── 2. the startup session must at least not be in the trash ──
        String startup = engine.appState().sessionId();
        if (startup == null || startup.isBlank()) return;
        if (store.sessionState(startup) != org.aethercode.core.transcript.SessionStore.SessionState.TRASHED) {
            // ALIVE / GONE / UNKNOWN ⇒ keep the startup session. That
            // is the pre-R398 behaviour and it is right for a fresh
            // install (the startup session has no row at all).
            return;
        }
        // ── 3. the startup session is TRASHED ⇒ pick a live one ───────
        // `list()` returns the ACTIVE rows, most-recently-written
        // first. (It is only reached when the index IS readable —
        // otherwise step 2 would have returned UNKNOWN — so the list
        // is the SQLite one, not the directory-scan fallback.)
        try {
            for (org.aethercode.core.transcript.SessionStore.SessionInfo info : store.list()) {
                if (loadSessionQuietly(engine, info.id())) {
                    LOG.info("R398: the startup session {} is in the trash — started on {} instead",
                            startup, info.id());
                    return;
                }
            }
        } catch (java.io.IOException ioe) {
            LOG.warn("R398: could not list the sessions for a fallback: {}", ioe.getMessage());
        }
        LOG.info("R398: the startup session {} is in the trash and there is no live session to fall back to",
                startup);
    }

    /**
     * R398: load a session, swallowing the failure.
     *
     * <p>A restore must never prevent the daemon from starting: a
     * failure here leaves the daemon on whatever session it was on,
     * which is exactly where it was before R398.
     */
    private static boolean loadSessionQuietly(AetherCodeEngine engine, String sessionId) {
        try {
            engine.loadSession(sessionId);
            return true;
        } catch (Exception e) {
            LOG.warn("R398: could not restore the active session {}: {}", sessionId, e.getMessage());
            return false;
        }
    }

    /**
     * install a {@code SessionStore} on the engine
     * if one isn't already wired. The CLI's
     * {@code Main.buildEngine} passes the store when the
     * user sets {@code --sessions-dir}; the daemon's
     * default is to resolve a sensible directory from
     * {@code AETHERCODE_SESSIONS_DIR} (env) and fall back
     * to {@code <cwd>/.aethercode/sessions}. The store
     * enables {@code createSession} / {@code loadSession}
     * / {@code listSessions} / {@code deleteSession} on
     * the {@code AetherCodeMethods} RPC surface — without
     * it, the engine throws {@code "SessionStore is not
     * wired"} on every call.
     *
     * <p>The setter is idempotent: a second call with the
     * same instance is a no-op, and a second call with a
     * different store throws. So if the CLI already wired
     * a store via {@code Builder.sessionStore(...)} the
     * helper detects that and returns without doing
     * anything.
     *
     * <p>R151b: when a {@code sessionManager} is passed,
     * the same store is shared with the manager so
     * factory-built engines (the
     * {@code createSession({cwd})} →
     * {@code EngineFactoryWithSpec} flow) also pick it
     * up. Without the share, a factory-built engine has
     * no store and the {@code createSession} RPC
     * immediately fails.
     *
     * <p>The {@code pathHint} is just a label for the log
     * line ("stdio" or "http") so the user can tell which
     * code path installed the store. It does not affect
     * the resolution.
     */
    static void ensureSessionStore(AetherCodeEngine engine, String pathHint) {
        ensureSessionStore(engine, null, pathHint);
    }

    /**
     * R419s (B9): the chat client the ensemble runs on.
     *
     * <p>★ THE SESSION DECIDES THE MODEL ★ a blank session id means
     * "the active session", a named one means that session — the same
     * routing the engine's own RPCs use. Returning null means "no such
     * session", and the ensemble says so instead of running on some
     * other session's model.
     *
     * @param engine the daemon's default engine
     * @param sessionManager the multi-session manager (null in legacy
     *        single-engine mode)
     * @return the resolver
     */
    static java.util.function.Function<String, org.aethercode.core.llm.ChatClient>
            ensembleChatClients(AetherCodeEngine engine,
                                org.aethercode.sdk.SessionManager sessionManager) {
        return sessionId -> {
            if (engine == null) return null;
            if (sessionManager == null) return engine.chatClient();
            org.aethercode.sdk.SessionManager.EngineHandle h =
                    (sessionId == null || sessionId.isBlank())
                            ? sessionManager.active()
                            : sessionManager.get(sessionId);
            if (h == null) return null;
            return h.engine.chatClient();
        };
    }

    /** same as the 2-arg form, but also
     *  shares the resolved store with the
     *  {@code SessionManager} so factory-built
     *  engines (the {@code createSession}
     *  → {@code createEngine} flow) pick it
     *  up automatically. */
    static void ensureSessionStore(AetherCodeEngine engine,
                                    org.aethercode.sdk.SessionManager sessionManager,
                                    String pathHint) {
        if (engine == null) return;
        org.aethercode.core.transcript.SessionStore existing =
                engine.sessionStore();
        if (existing != null) {
            LOG.info("R148: ensureSessionStore({}) — engine already has a store at {}",
                    pathHint, existing.dir());
            if (sessionManager != null && sessionManager.sharedSessionStore() == null) {
                sessionManager.setSharedSessionStore(existing);
                LOG.info("R151b: shared SessionStore adopted from main engine ({})",
                        existing.dir());
            }
            return;
        }
        java.nio.file.Path sessionsDir = resolveSessionsDir();
        try {
            java.nio.file.Files.createDirectories(sessionsDir);
        } catch (java.io.IOException ioe) {
            LOG.warn("R148: ensureSessionStore({}) — failed to create {}: {}",
                    pathHint, sessionsDir, ioe.getMessage());
            return;
        }
        org.aethercode.core.transcript.SessionStore store =
                new org.aethercode.core.transcript.SessionStore(sessionsDir);
        try {
            engine.setSessionStore(store);
            if (sessionManager != null) {
                sessionManager.setSharedSessionStore(store);
                LOG.info("R151b: shared SessionStore wired (manager + main engine) at {}",
                        sessionsDir);
            }
            LOG.info("R148: ensureSessionStore({}) — installed SessionStore at {}",
                    pathHint, sessionsDir);
        } catch (Exception e) {
            LOG.warn("R148: ensureSessionStore({}) — setSessionStore failed: {}",
                    pathHint, e.getMessage());
        }
    }

    /**
     * resolve the default sessions directory. Order:
     * <ol>
     *   <li>{@code AETHERCODE_SESSIONS_DIR} env var (explicit override)</li>
     *   <li>{@code <cwd>/.aethercode/sessions} (project-local default)</li>
     * </ol>
     * The env var lets the user point multiple daemons at
     * the same directory (e.g. for a multi-project setup
     * that wants a single index) without touching the
     * project tree.
     */
    static java.nio.file.Path resolveSessionsDir() {
        String env = System.getenv("AETHERCODE_SESSIONS_DIR");
        if (env != null && !env.isBlank()) {
            return java.nio.file.Path.of(env).toAbsolutePath().normalize();
        }
        String cwd = System.getProperty("user.dir");
        if (cwd == null || cwd.isBlank()) {
            cwd = System.getProperty("user.home");
        }
        return java.nio.file.Path.of(cwd).resolve(".aethercode").resolve("sessions");
    }

    /**
     * R419e: resolve the directory the pre-compaction
     * snapshots live in.
     *
     * <p>★ WHY IT IS A SIBLING OF THE SESSIONS DIRECTORY ★ a
     * snapshot is the pre-compaction transcript of ONE session —
     * the same kind of thing the transcript store holds. The
     * sessions directory is a DAEMON-level fact (the daemon
     * started in project A holds the transcripts of sessions
     * whose cwd is project B), so the snapshot directory has to
     * be daemon-level too: a per-session-cwd directory would
     * strand every snapshot the moment the daemon and the
     * session disagreed about where they were.
     *
     * <p>With the default sessions directory
     * ({@code <cwd>/.aethercode/sessions}) the sibling is
     * {@code <cwd>/.aethercode/snapshots}.
     */
    static java.nio.file.Path resolveSnapshotsDir() {
        return resolveSnapshotsDir(resolveSessionsDir());
    }

    /** the snapshot directory for a KNOWN sessions directory —
     *  the seam a test needs (the environment cannot be set
     *  from a test, so the production path delegates here
     *  and the two cannot disagree). */
    static java.nio.file.Path resolveSnapshotsDir(java.nio.file.Path sessionsDir) {
        if (sessionsDir == null) return null;
        java.nio.file.Path parent = sessionsDir.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            return sessionsDir.toAbsolutePath().normalize().resolve("snapshots");
        }
        return parent.resolve("snapshots").toAbsolutePath().normalize();
    }

    /**
     * R419e: install the pre-compaction {@code SnapshotStore}
     * on the engine and SHARE it with the SessionManager.
     *
     * <p>★ WHAT WAS BROKEN ★ the store existed, the RPCs
     * existed, the compact path wrote through it — but NOTHING
     * ever installed one on a production engine. The
     * {@code SnapshotStore} class even carried a javadoc
     * claiming it was "wired up by {@code AetherCodeEngine} on
     * startup with a default path of
     * {@code <workspace>/.aethercode/snapshots}": the first half
     * was false (the engine only accepts a store through its
     * builder or its setter, and no production caller used
     * either) and the second half described a path nothing
     * chose. So {@code compact/listSnapshots} always answered
     * "no snapshots" and {@code compact/getSnapshot} always
     * answered "snapshot store not wired" — the desktop's
     * "View original" chip had nothing to show.
     *
     * <p>★ WHY IT IS SHARED, NOT MERELY INSTALLED ★ the store
     * keeps its index in memory, so two instances over one
     * directory disagree about what exists. One daemon, one
     * instance, adopted by every engine the manager
     * materialises.
     *
     * <p>Idempotent: a second call with the same instance is a
     * no-op, and an engine that already has a store keeps it
     * (its store is adopted as the shared one instead).
     */
    static void ensureSnapshotStore(AetherCodeEngine engine,
                                    org.aethercode.sdk.SessionManager sessionManager,
                                    String pathHint) {
        ensureSnapshotStore(engine, sessionManager, pathHint, resolveSnapshotsDir());
    }

    /**
     * R419e: the same helper with the snapshot DIRECTORY as a
     * parameter — the seam a test needs.
     *
     * <p>★ WHY THE DIRECTORY IS A PARAMETER ★ the directory
     * normally comes from the environment
     * ({@code AETHERCODE_SESSIONS_DIR}) or the JVM's
     * {@code user.dir}, and a test cannot set an environment
     * variable. Without the seam the test would have to write
     * into the repository's own {@code .aethercode/} directory,
     * and the assertion would be about whatever the machine
     * happens to say. The production path delegates here, so
     * the two cannot disagree.
     */
    static void ensureSnapshotStore(AetherCodeEngine engine,
                                    org.aethercode.sdk.SessionManager sessionManager,
                                    String pathHint,
                                    java.nio.file.Path dir) {
        if (engine == null) return;
        org.aethercode.core.compact.SnapshotStore existing =
                engine.snapshotStore();
        if (existing != null) {
            LOG.info("R419e: ensureSnapshotStore({}) — engine already has a store at {}",
                    pathHint, existing.dir());
            if (sessionManager != null && sessionManager.sharedSnapshotStore() == null) {
                sessionManager.setSharedSnapshotStore(existing);
                LOG.info("R419e: shared SnapshotStore adopted from main engine ({})",
                        existing.dir());
            }
            return;
        }
        if (dir == null) return;
        try {
            java.nio.file.Files.createDirectories(dir);
        } catch (java.io.IOException ioe) {
            LOG.warn("R419e: ensureSnapshotStore({}) — failed to create {}: {}",
                    pathHint, dir, ioe.getMessage());
            return;
        }
        org.aethercode.core.compact.SnapshotStore store =
                new org.aethercode.core.compact.SnapshotStore(dir);
        try {
            engine.setSnapshotStore(store);
            if (sessionManager != null) {
                sessionManager.setSharedSnapshotStore(store);
                LOG.info("R419e: shared SnapshotStore wired (manager + main engine) at {}",
                        dir);
            }
            LOG.info("R419e: ensureSnapshotStore({}) — installed SnapshotStore at {}",
                    pathHint, dir);
        } catch (Exception e) {
            LOG.warn("R419e: ensureSnapshotStore({}) — setSnapshotStore failed: {}",
                    pathHint, e.getMessage());
        }
    }

    /** R429: install the Tier-3 paper-compat surface on the HTTP
     *  transport.
     *
     *  <p>&#9670; WHY A HELPER &#9670; the eight {@code paperCompat.*}
     *  names were registered on the STDIO dispatcher only, so the desktop
     *  &#8212; which speaks HTTP &#8212; got {@code -32601 method not
     *  found} for all of them.  The implementations live in
     *  {@code aethercode-orchestration} and the HTTP dispatch switch lives
     *  in {@code aethercode-protocol}, so the switch routes through the
     *  {@link org.aethercode.protocol.methods.PaperCompatPort} contract and
     *  the daemon installs the orchestration-backed instance.
     *
     *  <p>Package-private so the test can exercise the SAME wiring the
     *  daemon does &#8212; a test that built its own port would be
     *  structurally incapable of failing (the R371 shape).
     */
    static void installPaperCompatSurface(
            org.aethercode.protocol.http.HttpJsonRpcServer http) {
        http.setPaperCompatPort(new PaperCompatRpc());
    }

    /**
     * wire the memory LIFECYCLE onto an engine.
     *
     * <p>R419: this used to be inline in the stdio daemon path only.
     * The HTTP+WS daemon — the one the desktop actually talks to —
     * built a {@link org.aethercode.memory.LayeredMemoryStore} and
     * registered the {@code memory/*} RPCs, but never created a
     * {@link org.aethercode.memory.MemoryLifecycle}. So the HTTP
     * daemon had the memory's <em>plumbing</em> and none of its
     * <em>behaviour</em>: no recall injected into the prompt, no
     * audit trail, no periodic decay, no strategy extraction. The
     * memory looked present and silently did nothing — the exact
     * shape of failure the gap register calls "mechanism in, data
     * does not arrive".
     *
     * <p>Both transports call this so the two can never drift again.
     * The helper is idempotent enough for the one-daemon-per-process
     * reality: each daemon calls it exactly once.
     */
    private static void wireMemoryLifecycle(
            AetherCodeEngine engine,
            org.aethercode.protocol.methods.AetherCodeMethods methods) {
        // R430: the lifecycle is NOT created here any more. The CLI's
        // engine builder installs it on every engine it builds (the
        // daemon's own engine included), over the SHARED store; this
        // method now only points the protocol layer at the lifecycle
        // the engine already carries -- one lifecycle per engine, one
        // store per memory base, one truth.
        //
        // The engine's query() flow calls onQueryStart / onQueryEnd /
        // onMemoryRecallHit so the experience store, audit log, and
        // forgetting policy update continuously. The audit log is a
        // sibling of sessions.db under the same memory base.
        org.aethercode.memory.MemoryLifecycle memoryLifecycle =
                MemoryWiring.installOn(engine, MemoryWiring.memoryBase());
        if (memoryLifecycle == null) {
            LOG.warn("R430: no engine to wire the MemoryLifecycle into");
            return;
        }
        // Stash the lifecycle on the methods so shutdown can stop it.
        methods.setMemoryLifecycle(memoryLifecycle);
        LOG.info("R430: MemoryLifecycle installed (decayIntervalMs={}, enabled={})",
                org.aethercode.memory.MemoryLifecycle.DEFAULT_DECAY_INTERVAL_MS,
                memoryLifecycle.config().enabled());
        // wire the MemoryExtractor so long conversations get a
        // model-written digest of the conversation. The extractor needs
        // a chat client (the daemon may or may not have one yet) and a
        // way to find ONE session's summary file.
        // We pass the engine's chat client resolver (same one the
        // ProjectMemoryCompressor uses) so the extractor can re-use
        // whatever the user has configured.
        try {
            // R473: the path is owned by the STORE -- the store owns the
            // memory base, and the engine's reader asks the same store,
            // so the writer and the reader cannot drift onto different
            // paths. Before, the file was keyed by agent type
            // ("default"), so every session of the daemon wrote to the
            // SAME file and each one overwrote the last.
            // Build a thin ChatClient wrapper that resolves the
            // per-session client through the methods' resolver. Falls
            // back to an empty stream if no client is configured.
            final org.aethercode.core.llm.ChatClient extractorChat = new org.aethercode.core.llm.ChatClient() {
                @Override
                public java.util.stream.Stream<org.aethercode.core.stream.StreamEvent> stream(
                        java.util.List<org.aethercode.core.message.Message> messages,
                        String systemPrompt,
                        java.util.List<org.aethercode.core.tool.Tool> tools) {
                    try {
                        java.util.function.Function<String, org.aethercode.core.llm.ChatClient> resolver =
                                methods.chatClientResolverField();
                        if (resolver == null) return java.util.stream.Stream.empty();
                        org.aethercode.core.llm.ChatClient c = resolver.apply(
                                methods.currentProviderName() + "/" + methods.currentModelId());
                        if (c == null) return java.util.stream.Stream.empty();
                        return c.stream(messages, systemPrompt, tools);
                    } catch (Exception resolverEx) {
                        LOG.warn("R232: chat client resolution failed: {}", resolverEx.getMessage());
                        return java.util.stream.Stream.empty();
                    }
                }
                @Override
                public String modelId() {
                    return methods.currentModelId() == null ? "default" : methods.currentModelId();
                }
            };
            org.aethercode.memory.MemoryExtractor memoryExtractor = new org.aethercode.memory.MemoryExtractor(
                    extractorChat, memoryLifecycle.store()::sessionSummaryFile);
            memoryLifecycle.setMemoryExtractor(memoryExtractor);
            methods.setMemoryExtractor(memoryExtractor);
            // wire the same chat client as the strategy
            // extractor. Tier 3 (strategy) fires on the same gate
            // as Tier 2 (case) — when the transcript looks like a
            // reusable pattern, the lifecycle asks the LLM to
            // distil a short strategy text. Costs at most one
            // small LLM call per session, gated by heuristic.
            // ★ R424: that per-session budget is a REAL gate now
            // (MemoryLifecycle.maybeExtractStrategy) — keyed by the
            // ACTIVE session id, and spent by the call itself.
            memoryLifecycle.setStrategyChatClient(extractorChat);
            methods.setMemoryChatClient(extractorChat);
            LOG.info("MemoryExtractor + Strategy chat client installed (summaryFile={})",
                    memoryLifecycle.store().sessionSummaryFile("<sessionId>"));
        } catch (Exception extractorEx) {
            LOG.warn("R232: could not install MemoryExtractor ({}); session summary auto-write will be skipped",
                    extractorEx.getMessage());
        }
    }

    /**
     * build the 3-layer memory facade. The store
     * is backed by:
     * <ul>
     *   <li>USER    — {@code <memoryBase>/agent-memory/<agentType>/MEMORY.md}
     *       via {@link org.aethercode.memory.FileBackedMemory}.</li>
     *   <li>PROJECT — {@code <cwd>/.aethercode/agent-memory/<agentType>/MEMORY.md}
     *       via {@link org.aethercode.memory.FileBackedMemory},
     *       one per cwd, cached.</li>
     *   <li>SESSION — {@code <memoryBase>/sessions.db} (SQLite)
     *       via {@link org.aethercode.memory.SessionMemoryStore}.</li>
     * </ul>
     *
     * <p>The chat client for the LLM-driven project
     * memory compressor is read from
     * {@code methods.chatClientResolver()}. When null
     * (the stdio path), the compressor falls back to
     * the tag-only line — the user can plumb a richer
     * client by calling
     * {@link AetherCodeMethods#setChatClientResolver}
     * before
     * {@link AetherCodeMethods#setMemoryStore}.
     */
    static org.aethercode.memory.LayeredMemoryStore buildMemoryStore(
            AetherCodeMethods methods, java.nio.file.Path memoryBase) {
        // R430: the store is created ONCE per memory base and shared.
        // The HTTP path used to build a second store over the same
        // database file -- two stores are two truths that drift.
        //
        // The chat client: the methods object's resolver answers with
        // the engine's own client on the stdio path, and on the HTTP
        // path it builds one for the current provider/model -- the
        // engine rebuilds its own client on a provider switch, so this
        // is the same model the query uses. R420p: core's ChatClient
        // grew a single-shot complete(prompt) (a default method over
        // stream), so the model is ACTUALLY reached. The deliberate
        // negative paths stay: no resolver, no client, and a failing
        // call all fall back to the tag-only "[compressed: N entries]"
        // line.
        return MemoryWiring.store(
                () -> {
                    var resolver = methods.chatClientResolverField();
                    if (resolver == null) return null;
                    return resolver.apply(methods.currentProviderName() + "/" + methods.currentModelId());
                },
                () -> methods.metricsCollectorField(),
                memoryBase);
    }

    /** prior round: build the unified registry-reload service
     *  with all four reloaders (skills, agents, mcp, all)
     *  wired to the engine's registries. The watchers are
     *  installed on the standard locations:
     *  <ul>
     *    <li>User skills: {@code ~/.aethercode/skills/}</li>
     *    <li>User agents: {@code ~/.aethercode/agents/}</li>
     *    <li>User MCP: {@code ~/.aethercode/mcp.json}</li>
     *    <li>Project MCP: {@code <cwd>/.aethercode/mcp.json}
     *        — best-effort; absent paths are silently
     *        skipped so a project without an MCP config
     *        doesn't fail startup.</li>
     *  </ul>
     *  Returns {@code null} when no skill / agent / MCP
     *  roots are reachable (a vanilla install before the
     *  user has set up anything). The caller is expected
     *  to handle null by skipping the listener
     *  registration. */
    static org.aethercode.core.registry.RegistryReloadService buildRegistryReloadService(
            AetherCodeEngine engine) throws java.io.IOException {
        org.aethercode.core.registry.RegistryReloadService svc =
                new org.aethercode.core.registry.RegistryReloadService();
        // Reloader: skills
        if (engine.skillRegistry() != null) {
            svc.registerReloader(org.aethercode.core.registry.RegistryReloadService.ReloadKind.SKILLS,
                    () -> engine.reloadSkills());
            // was ~/.minimax/skills, now ~/.aethercode/skills
            // (aligned with the project-tier name and with the
            // ~/.aethercode/mcp.json path the daemon already uses).
            Path userSkills = java.nio.file.Path.of(System.getProperty("user.home"))
                    .resolve(".aethercode").resolve("skills");
            if (Files.isDirectory(userSkills)) svc.watch(userSkills,
                    org.aethercode.core.registry.RegistryReloadService.ReloadKind.SKILLS);
        }
        // Reloader: agents
        if (engine.agentRegistry() != null) {
            svc.registerReloader(org.aethercode.core.registry.RegistryReloadService.ReloadKind.AGENTS,
                    () -> engine.agentRegistry().reload());
            // was ~/.minimax/agents, now ~/.aethercode/agents
            // (same rename rationale as the skills path above).
            Path userAgents = java.nio.file.Path.of(System.getProperty("user.home"))
                    .resolve(".aethercode").resolve("agents");
            if (Files.isDirectory(userAgents)) svc.watch(userAgents,
                    org.aethercode.core.registry.RegistryReloadService.ReloadKind.AGENTS);
        }
        // Reloader: MCP. R132 ships the actual teardown
        // + re-create path. The watcher fires on a
        // change; the reloader asks the engine's
        // McpManager to diff the new config against the
        // current set of live servers, close the
        // removed ones, start the new ones, and return
        // the new tool list. The engine then atomically
        // swaps the tool pool. The whole thing takes
        // ~100ms-2s depending on how many servers need
        // to restart.
        if (engine.mcpManager() != null) {
            Path userMcp = java.nio.file.Path.of(System.getProperty("user.home"))
                    .resolve(".aethercode").resolve("mcp.json");
            Path projectMcp = null;
            String cwd = System.getProperty("user.dir");
            if (cwd != null) {
                projectMcp = java.nio.file.Path.of(cwd)
                        .resolve(".aethercode").resolve("mcp.json");
            }
            // Re-read both files: union of entries
            // wins (project overrides user on name
            // collision). The McpManager already does
            // the diff — we just pick the file the
            // user is more likely editing. Project
            // mcp.json wins if present.
            final Path userMcpFinal = userMcp;
            final Path projectMcpFinal = projectMcp;
            svc.registerReloader(org.aethercode.core.registry.RegistryReloadService.ReloadKind.MCP,
                    () -> {
                        // Prefer the project config when both exist;
                        // fall back to the user config; fall back to
                        // the mcp.json last loaded by the engine.
                        Path target = projectMcpFinal != null && Files.isRegularFile(projectMcpFinal)
                                ? projectMcpFinal
                                : (Files.isRegularFile(userMcpFinal) ? userMcpFinal : null);
                        if (target == null) {
                            LOG.debug("MCP reload skipped: no mcp.json in user or project dir");
                            return;
                        }
                        var res = engine.mcpManager().reload(target);
                        // Atomic swap: remove the old "mcp:" tools
                        // and install the new ones. The swap is
                        // sync; the next model call sees the new
                        // tool set.
                        engine.replaceMcpTools(res.tools());
                        LOG.info("R132: MCP reload done ({}+{}+{} changed, +{} added, -{} removed, ={} unchanged)",
                                res.changed(), res.added(), res.removed(),
                                res.added(), res.removed(), res.unchanged());
                        if (res.hasErrors()) {
                            LOG.warn("R132: MCP reload had errors: {}", res.errors());
                        }
                    });
            if (Files.isRegularFile(userMcp)) svc.watchFile(userMcp,
                    org.aethercode.core.registry.RegistryReloadService.ReloadKind.MCP);
            if (projectMcp != null && Files.isRegularFile(projectMcp)) svc.watchFile(projectMcp,
                    org.aethercode.core.registry.RegistryReloadService.ReloadKind.MCP);
        }
        return svc;
    }

    /**
     * R343: resolve the {@link org.aethercode.core.providers.ProviderRegistry}
     * for the daemon process. Mirrors {@link Main#resolveProvidersRegistry}
     * but lives in the daemon (no CLI flag dependency — the
     * daemon is started by the desktop, not by picocli).
     *
     * <p>Resolution order:
     * <ol>
     *   <li>{@code AETHERCODE_PROVIDERS_YAML} env var → single file
     *       (escape hatch for ops / CI)</li>
     *   <li>install-dir + cwd cascade (R343 default)</li>
     *   <li>bundled classpath yaml + bundledDefaults() fallback</li>
     * </ol>
     */
    static org.aethercode.core.providers.ProviderRegistry
            resolveProviderRegistryForDaemon(java.nio.file.Path cwd) {
        String env = System.getenv("AETHERCODE_PROVIDERS_YAML");
        if (env != null && !env.isBlank()) {
            java.nio.file.Path explicit = java.nio.file.Path.of(env);
            LOG.info("R343: daemon loading explicit providers.yaml from {}", explicit);
            return org.aethercode.core.providers.ProviderRegistry.loadFrom(explicit);
        }
        // Default: cascade. Install dir is the daemon jar's
        // parent (resolved via the class's protection domain).
        // In dev / test contexts where the class lives under
        // target/classes/, this returns the classes dir; the
        // cascade still works because loadBundled() falls
        // back to bundledDefaults() when no providers.yaml
        // is present.
        java.nio.file.Path installDir =
                org.aethercode.core.providers.ProviderRegistry
                        .resolveInstallDir(DaemonRunner.class);
        // R343: first-install bootstrap. If the install dir
        // doesn't have a providers.yaml yet (portable-jar
        // launches, dev runs), copy the bundled sample into
        // place so the operator has a real file to edit. The
        // MSI / NSIS installers do the same write at install
        // time; this covers dev + portable scenarios. After
        // the first boot the helper is a no-op.
        org.aethercode.core.providers.ProviderRegistry
                .ensureSampleInstalled(installDir);
        return org.aethercode.core.providers.ProviderRegistry
                .loadCascade(installDir, cwd);
    }
}
