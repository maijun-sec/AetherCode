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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.memory.ForgettingPolicy;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.MemoryCompressionReporter;
import org.aethercode.memory.MemoryLifecycle;
import org.aethercode.memory.ProjectMemoryCompressor;
import org.aethercode.memory.SessionMemoryStore;
import org.aethercode.sdk.AetherCodeEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * R430: the memory wiring, owned ONCE per memory base and installed on
 * EVERY engine.
 *
 * <p>&#9670; THE DEFECT THIS EXISTS FOR &#9670; before this round the daemon
 * built its own store and lifecycle inside {@code DaemonRunner}, and the
 * OTHER three ways the CLI builds an engine had <b>no memory at all</b>:
 * the headless {@code --print} run, the headless {@code --stream-json} run,
 * and the engines the {@code createEngine} RPC materialises for a new
 * session.  Those engines recalled nothing, audited nothing, decayed
 * nothing and extracted nothing &#8212; the memory looked installed (the
 * daemon's own engine had it) and was silently absent everywhere else.
 *
 * <p>&#9670; WHY THE STORE IS SHARED &#9670; the store is the DATA: the
 * user / project / session tiers, the SQLite session store, the
 * compressor.  Two stores over one database file are two truths that
 * drift, so one store per memory base is created and shared &#8212; the
 * daemon reuses it instead of building a second one (the HTTP path used
 * to build one of its own).
 *
 * <p>&#9670; WHY THE LIFECYCLE IS PER ENGINE &#9670; the lifecycle carries
 * PER-SESSION state: the active session id, the current working buffer,
 * the per-query tool names.  One lifecycle shared by N engines would let a
 * concurrent session overwrite another session's id, and the R423 filter
 * ("exclude this session's own entries") would then fire against the
 * wrong id &#8212; a session could be handed another session's summary.
 *
 * <p>&#9670; WHY ONLY THE FIRST LIFECYCLE RUNS THE DECAY &#9670; the
 * periodic decay is a STORE-level job (it scans the tiers and forgets
 * what expired).  Running it once per engine would mean N passes over one
 * store.
 *
 * <p>&#9670; THE CHAT CLIENT &#9670; the memory compressor asks the model
 * through the ENGINE's own client.  On the stdio path the daemon's
 * resolver already answered with {@code engine.chatClient()}, and on the
 * HTTP path the engine rebuilds its client when the provider switches
 * (see {@code AetherCodeMethods.switchProvider}) &#8212; so this is the
 * same model the query uses, and it is available on the headless paths
 * too (where there is no resolver at all).
 */
final class MemoryWiring {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryWiring.class);

    private static final Object LOCK = new Object();

    /** one store per memory base (production has exactly one base). */
    private static final Map<Path, LayeredMemoryStore> STORES = new LinkedHashMap<>();

    /** the decay scheduler runs once per process, not once per engine. */
    private static boolean decayStarted;

    private MemoryWiring() {
    }

    /** test seam: point the process's memory base somewhere else. */
    private static volatile Path baseOverride;

    /** the process's memory base (the same one the daemon uses). */
    static Path memoryBase() {
        Path override = baseOverride;
        if (override != null) return override;
        return Path.of(System.getProperty("user.home")).resolve(".aethercode");
    }

    /** test seam: redirect the memory base (a test must not write into the
     *  user's real ~/.aethercode). */
    static void setMemoryBaseForTesting(Path base) {
        baseOverride = base;
    }

    /**
     * the store for this memory base &#8212; created on first use, shared
     * afterwards.
     */
    static LayeredMemoryStore store(Supplier<ChatClient> chat,
                                    Supplier<MetricsCollector> metrics,
                                    Path base) {
        synchronized (LOCK) {
            LayeredMemoryStore existing = STORES.get(base);
            if (existing != null) return existing;
            LayeredMemoryStore created = newStore(chat, metrics, base);
            STORES.put(base, created);
            LOG.info("R430: memory store created (base={})", base);
            return created;
        }
    }

    /**
     * install a REAL lifecycle over the shared store on this engine.
     *
     * <p>Idempotent: an engine that already carries a real lifecycle keeps
     * it, so the CLI's engine builder and the daemon's wiring cannot end
     * up with two lifecycles (two truths) on one engine.
     *
     * @return the lifecycle the engine now carries, or null when there is
     *         no engine to install on.
     */
    static MemoryLifecycle installOn(AetherCodeEngine engine, Path base) {
        if (engine == null) return null;
        MemoryLifecycle existing = engine.memoryLifecycle();
        if (existing != null && existing.store() != null) {
            // already a real one (the engine's default is a disabled
            // no-op with no store) => keep it: one lifecycle per engine.
            return existing;
        }
        LayeredMemoryStore shared = store(engine::chatClient, engine::metrics, base);
        MemoryLifecycle lifecycle = new MemoryLifecycle(
                "daemon-" + UUID.randomUUID(), "default",
                shared, ForgettingPolicy.defaults(),
                MemoryAudit.enable(base), MemoryLifecycle.Config.defaults());
        synchronized (LOCK) {
            if (!decayStarted) {
                decayStarted = true;
                lifecycle.start();
            }
        }
        engine.setMemoryLifecycle(lifecycle);
        // ★ R490: THE DECAY PASS REACHES EVERY PROJECT, NOT ONLY THE CURRENT
        //   ONE ★ the PROJECT scope's memory lives inside each project, so
        //   the memory base cannot say which projects exist -- but the
        //   session index can: every session row carries the cwd it ran in.
        //   => ⇒ The lifecycle gets a SUPPLIER of those cwds and reads it
        //   when the pass runs (the engine's SessionStore is installed
        //   after this method returns, so a snapshot taken here would be
        //   empty).
        lifecycle.setProjectScopeSource(() -> knownProjectCwds(engine, shared));
        LOG.info("R430: memory lifecycle installed (store={}, enabled={})",
                shared != null, lifecycle.config().enabled());
        return lifecycle;
    }

    /**
     * ★ R490: THE PROJECTS THIS USER HAS WORKED IN ★
     *
     * <p>Read from the engine's session index: every session row carries the
     * directory it ran in.  The list is read fresh on every decay pass, so a
     * project the user opened after the daemon started is covered too.
     *
     * <p>★ A FAILING READ IS NOT A FAILING DECAY ★ the pass then covers the
     * current project only, which is what it did before this round.
     */
    private static java.util.List<String> knownProjectCwds(AetherCodeEngine engine,
                                                          LayeredMemoryStore store) {
        // ★ R495: TWO HALVES, EACH ISOLATED ★ the session index knows the
        //   projects this daemon ran in; the product's own list knows the
        //   projects the USER has worked in (it survives a deleted session
        //   row).  A failing half must not take the other one down.
        java.util.LinkedHashSet<String> cwds = new java.util.LinkedHashSet<>();
        try {
            org.aethercode.core.transcript.SessionStore sessionStore = engine.sessionStore();
            if (sessionStore != null) {
                for (org.aethercode.core.transcript.SessionStore.SessionInfo info : sessionStore.list()) {
                    if (info == null) continue;
                    String cwd = info.cwd();
                    if (cwd == null || cwd.isBlank()) continue;
                    cwds.add(cwd);
                }
            }
        } catch (Exception e) {
            LOG.warn("R490: the session-index half of the project list failed: {}",
                    e.getMessage());
        }
        try {
            if (store != null) {
                for (String cwd : store.knownProjectCwds()) {
                    if (cwd == null || cwd.isBlank()) continue;
                    cwds.add(cwd);
                }
            }
        } catch (Exception e) {
            LOG.warn("R495: the product's own half of the project list failed: {}",
                    e.getMessage());
        }
        return new java.util.ArrayList<>(cwds);
    }

    /**
     * build a fresh store over a memory base.
     *
     * <p>The compressor asks the model through {@code chat}; with no client
     * (or a failing call) it falls back to the tag-only
     * "[compressed: N entries]" line &#8212; that negative path is
     * deliberate and stays.
     */
    static LayeredMemoryStore newStore(Supplier<ChatClient> chat,
                                        Supplier<MetricsCollector> metrics,
                                        Path base) {
        try {
            Files.createDirectories(base);
        } catch (Exception ignore) {
        }
        String agentType = "default";
        Path dbFile = base.resolve("sessions.db");
        SessionMemoryStore sessionStore = new SessionMemoryStore(dbFile);
        ProjectMemoryCompressor.ChatClient client = prompt -> {
            try {
                ChatClient c = chat == null ? null : chat.get();
                if (c == null) return Optional.empty();
                return c.complete(prompt);
            } catch (Exception e) {
                LOG.warn("compressor chat failed: {}", e.getMessage());
                return Optional.empty();
            }
        };
        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(client);
        // R420r (B23): the memory side's own counters. The collector is
        // resolved at CALL time -- the engine may not be attached yet when
        // this method runs.
        // ★ R469: the event carries the fidelity score too ★ the flag
        // alone could not tell "the summary kept everything" from "the
        // summary kept nothing", and the tag-only fallback keeps NOTHING.
        MemoryCompressionReporter reporter = event -> {
            MetricsCollector mc = metrics == null ? null : metrics.get();
            if (mc != null) {
                mc.incMemoryCompression(event.usedModelSummary(),
                        event.entriesCollapsed(),
                        event.fidelityMeasured(),
                        event.fidelityScore());
            }
            LOG.info("R469: memory compression collapsed {} entries into {}; "
                            + "fidelity={} (measured={})",
                    event.entriesCollapsed(), event.entriesAfter(),
                    event.fidelityScore(), event.fidelityMeasured());
        };
        compressor.setCompressionReporter(reporter);
        LayeredMemoryStore layered = new LayeredMemoryStore(
                base, agentType, sessionStore, compressor,
                // R280: production defaults -- compress once project memory
                // has more than 20 session-change entries, keep the most
                // recent 5 verbatim.
                20, 5, true);
        layered.setCompressionReporter(reporter);
        return layered;
    }

    /** test seam: forget the stores this process created.
     *
     *  <p>The session store's SQLite handle is closed first: on Windows an
     *  open file cannot be deleted, so a test whose @TempDir holds the
     *  database would fail in its own cleanup. */
    static void clearForTesting() {
        synchronized (LOCK) {
            for (LayeredMemoryStore s : STORES.values()) {
                try {
                    if (s.sessionStore() != null) s.sessionStore().close();
                } catch (Exception ignore) {
                    // the test is tearing down; a failed close must not mask it
                }
            }
            STORES.clear();
            decayStarted = false;
        }
    }
}
