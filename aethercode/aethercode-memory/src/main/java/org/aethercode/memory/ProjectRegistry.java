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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.aethercode.core.config.SecureFilePermissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * R495: THE LIST OF PROJECTS THIS USER HAS WORKED IN, KEPT BY THE PRODUCT.
 *
 * <p>WHY THIS EXISTS: the PROJECT scope's memory lives INSIDE each project
 * (<cwd>/.aethercode/agent-memory/<agentType>), so the memory base cannot say
 * which projects exist -- and the session index cannot either: a session row
 * can be deleted, a session can live on another machine, and memory can be
 * copied in from somewhere else.  A project whose memory exists but whose
 * session row does not would never be visited by the decay pass.
 *
 * <p>SO THE PRODUCT KEEPS ITS OWN LIST: one file, under the memory base
 * (<memoryBase>/projects.json).  It is written when a project store is opened
 * and it persists across runs, so a project the user has worked in stays known
 * even when no session row survives.
 *
 * <p>WHAT IT IS NOT: it is not a source of truth about the filesystem.  An
 * entry can name a directory that no longer exists, which is why
 * {@link #pruneMissing()} exists.
 *
 * <p>THE LIST IS CACHED IN MEMORY: {@link #remember(String)} is called on
 * every project-scope read, so it must not re-read the file every time; the
 * file is written only when the set actually changes.
 */
public final class ProjectRegistry {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectRegistry.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    /** the file the list lives in. */
    private final Path file;

    /** the known projects; null until the file has been read once. */
    private LinkedHashSet<String> known;

    public ProjectRegistry(Path memoryBase) {
        this.file = (memoryBase == null ? Path.of(".") : memoryBase).resolve("projects.json");
    }

    /** The file the list lives in. */
    public Path file() {
        return file;
    }

    /**
     * Remember a project.  A no-op when it is already known.
     */
    public synchronized void remember(String cwd) {
        if (cwd == null || cwd.isBlank()) return;
        LinkedHashSet<String> current = load();
        if (current.contains(cwd)) return;
        current.add(cwd);
        persist(current);
    }

    /** Every project this product knows about. */
    public synchronized List<String> projects() {
        return new ArrayList<>(load());
    }

    /** Forget one project.  True when it was there. */
    public synchronized boolean forget(String cwd) {
        if (cwd == null) return false;
        LinkedHashSet<String> current = load();
        if (!current.remove(cwd)) return false;
        persist(current);
        return true;
    }

    /**
     * Drop the entries whose directory is gone.  Returns how many were dropped.
     */
    public synchronized int pruneMissing() {
        LinkedHashSet<String> current = load();
        LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (String cwd : current) {
            if (cwd != null && !cwd.isBlank() && Files.isDirectory(Path.of(cwd))) {
                kept.add(cwd);
            }
        }
        int dropped = current.size() - kept.size();
        if (dropped > 0) persist(kept);
        return dropped;
    }

    /** Read the file once, then keep it in memory. */
    private LinkedHashSet<String> load() {
        if (known != null) return known;
        LinkedHashSet<String> loaded = new LinkedHashSet<>();
        if (Files.isRegularFile(file)) {
            try {
                List<String> items = MAPPER.readValue(file.toFile(),
                        new TypeReference<List<String>>() {});
                if (items != null) {
                    for (String item : items) {
                        if (item != null && !item.isBlank()) loaded.add(item);
                    }
                }
            } catch (Exception e) {
                // ★ A BROKEN LIST MUST NOT BREAK THE PRODUCT ★ a file that
                //   cannot be parsed is an empty list, not a crash: the
                //   registry is a convenience, not the truth about disk.
                LOG.warn("R495: the project list could not be read: {}", e.getMessage());
            }
        }
        known = loaded;
        return known;
    }

    private void persist(LinkedHashSet<String> current) {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, MAPPER.writeValueAsString(new ArrayList<>(current)),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            SecureFilePermissions.applyOwnerReadWriteOnly(file);
        } catch (IOException e) {
            LOG.warn("R495: the project list could not be written: {}", e.getMessage());
        }
        // ★ R495: THE CACHE MUST FOLLOW THE FILE ★ this method used to write
        //   the list and leave the in-memory copy alone -- so a process that
        //   had just forgotten a project still reported it, and the file and
        //   the reader disagreed.  The cache is this process's belief about
        //   the list; it is updated even when the write failed, because a
        //   failed write must not make the reader believe something the
        //   process has already decided against.
        known = current;
    }
}
