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
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.aethercode.core.config.SecureFilePermissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * a simple, file-backed memory store. Persists {@link MemoryItem}
 * records to a single JSON file under the project's memory directory.
 *
 * <p>This sits below the topic-file convention of {@link MemoryEntrypoint} —
 * it's a low-level utility used by tools that want to keep small
 * structured records (e.g. bookmarks, recent commands, todo items)
 * without rolling their own JSON marshalling.
 *
 * <p>★ R419h: THE FILE IS NOT THE ENTRYPOINT ★ this store used to
 * live at {@code MEMORY.md} — the SAME path as the entrypoint index
 * the agent maintains. Two conventions, one filename, and
 * whichever wrote last destroyed the other: one memory entry
 * rewrote the agent's index, and the agent's index rewrite wiped
 * the entries. The entries now live in
 * {@link MemoryPaths#ENTRIES_FILENAME} and the index keeps
 * {@code MEMORY.md}. A store opened on the legacy path migrates
 * the file on load (see {@code migrateLegacyEntrypoint}).
 */
public class FileBackedMemory {

    private static final Logger LOG = LoggerFactory.getLogger(FileBackedMemory.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path file;
    private final List<MemoryItem> items = new ArrayList<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private boolean dirty = false;

    public FileBackedMemory(Path file) {
        this.file = file;
        load();
    }

    public Path file() { return file; }

    public synchronized MemoryItem add(String content, String scope, List<String> tags) {
        return add(content, scope, tags, Sensitivity.INTERNAL);
    }

    /** R230 (G10): add with explicit sensitivity. */
    public synchronized MemoryItem add(String content, String scope, List<String> tags, Sensitivity sensitivity) {
        Objects.requireNonNull(content, "content");
        MemoryItem item = new MemoryItem(
                UUID.randomUUID().toString(),
                content,
                scope == null ? "user" : scope,
                tags == null ? List.of() : List.copyOf(tags),
                Instant.now(),
                Instant.now(),
                sensitivity == null ? Sensitivity.INTERNAL : sensitivity,
                0L,
                Instant.now());
        lock.writeLock().lock();
        try {
            items.add(item);
            dirty = true;
            persist();
        } finally { lock.writeLock().unlock(); }
        return item;
    }

    /**
     * R230 (G3): bump the access counter and last-accessed timestamp for an item.
     *
     * <p>★ R473: the counter's meaning, spelled out where it is bumped ★
     * this counts SURFACINGS (the item was put in front of the model) and
     * single-item reads by the user. It does NOT count "the model used
     * it" — see {@link MemoryItem#accessCount()}.
     */
    public synchronized Optional<MemoryItem> touch(String id) {
        if (id == null) return Optional.empty();
        lock.writeLock().lock();
        try {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id().equals(id)) {
                    MemoryItem cur = items.get(i);
                    MemoryItem upd = new MemoryItem(
                            cur.id(), cur.content(), cur.scope(), cur.tags(),
                            cur.createdAt(), Instant.now(),
                            cur.sensitivity(), cur.accessCount() + 1, Instant.now());
                    items.set(i, upd);
                    persist();
                    return Optional.of(upd);
                }
            }
            return Optional.empty();
        } finally { lock.writeLock().unlock(); }
    }

    /** R230 (G10): set the sensitivity label on an existing item. */
    public synchronized Optional<MemoryItem> setSensitivity(String id, Sensitivity sensitivity) {
        if (id == null || sensitivity == null) return Optional.empty();
        lock.writeLock().lock();
        try {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id().equals(id)) {
                    MemoryItem cur = items.get(i);
                    MemoryItem upd = new MemoryItem(
                            cur.id(), cur.content(), cur.scope(), cur.tags(),
                            cur.createdAt(), Instant.now(),
                            sensitivity, cur.accessCount(), cur.lastAccessedAt());
                    items.set(i, upd);
                    persist();
                    return Optional.of(upd);
                }
            }
            return Optional.empty();
        } finally { lock.writeLock().unlock(); }
    }

    public synchronized boolean remove(String id) {
        lock.writeLock().lock();
        try {
            boolean removed = items.removeIf(i -> i.id().equals(id));
            if (removed) persist();
            return removed;
        } finally { lock.writeLock().unlock(); }
    }

    // ------------------------------------------------------------------
    // R419: the soft-delete path.
    //
    // ForgettingPolicy's class javadoc has always promised that a
    // low-score item is "tombstoned (moved to `.trash/`)" — but the
    // decay pass called remove(), which is a HARD delete. A promise
    // the code does not keep is worse than no promise: the user
    // believes a forgotten memory is recoverable and finds out it is
    // gone. This is the `.trash/` the javadoc described.
    // ------------------------------------------------------------------

    /** the trash directory that sits next to this store's file. */
    private Path trashDir() {
        Path parent = file.getParent();
        return (parent == null ? Path.of(".") : parent).resolve(".trash");
    }

    /** the trash file for this store (one file per store, so a user
     *  store and a project store in the same directory don't collide). */
    private Path trashFile() {
        return trashDir().resolve(file.getFileName().toString() + ".json");
    }

    /**
     * move an item to the trash instead of deleting it.
     *
     * <p>The item leaves the live list (so it stops being recalled)
     * but is written to {@code .trash/} first, so it can be restored
     * with {@link #restore(String)}. If the trash write fails the
     * item stays live — a failed soft-delete must not turn into a
     * silent hard-delete.
     *
     * @return true iff the item existed and was moved.
     */
    public synchronized boolean tombstone(String id) {
        if (id == null) return false;
        lock.writeLock().lock();
        try {
            MemoryItem target = null;
            for (MemoryItem i : items) {
                if (i.id().equals(id)) { target = i; break; }
            }
            if (target == null) return false;
            // write the trash FIRST. if this throws, the item is
            // still live and nothing is lost.
            List<MemoryItem> bin = readTrash();
            bin.add(target);
            writeTrash(bin);
            items.removeIf(i -> i.id().equals(id));
            persist();
            return true;
        } catch (IOException e) {
            throw new RuntimeException("failed to tombstone memory item: " + e.getMessage(), e);
        } finally { lock.writeLock().unlock(); }
    }

    /** the items currently sitting in the trash. */
    public List<MemoryItem> trashed() {
        lock.readLock().lock();
        try { return List.copyOf(readTrash()); }
        finally { lock.readLock().unlock(); }
    }

    /**
     * put a tombstoned item back into the live store.
     *
     * @return true iff the item was in the trash and is now live.
     */
    public synchronized boolean restore(String id) {
        if (id == null) return false;
        lock.writeLock().lock();
        try {
            List<MemoryItem> bin = readTrash();
            MemoryItem target = null;
            for (MemoryItem i : bin) {
                if (i.id().equals(id)) { target = i; break; }
            }
            if (target == null) return false;
            bin.removeIf(i -> i.id().equals(id));
            writeTrash(bin);
            items.add(target);
            persist();
            return true;
        } catch (IOException e) {
            throw new RuntimeException("failed to restore memory item: " + e.getMessage(), e);
        } finally { lock.writeLock().unlock(); }
    }

    private List<MemoryItem> readTrash() {
        Path tf = trashFile();
        if (!Files.exists(tf)) return new ArrayList<>();
        try {
            String json = Files.readString(tf);
            if (json.isBlank()) return new ArrayList<>();
            List<MemoryItem> parsed = MAPPER.readValue(json, new TypeReference<List<MemoryItem>>() {});
            return parsed == null ? new ArrayList<>() : new ArrayList<>(parsed);
        } catch (IOException e) {
            // a corrupt trash must not break the live store. the
            // items are lost, but the live data is untouched.
            return new ArrayList<>();
        }
    }

    private void writeTrash(List<MemoryItem> bin) throws IOException {
        Path tf = trashFile();
        Files.createDirectories(tf.getParent());
        Files.writeString(tf, MAPPER.writeValueAsString(bin),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        SecureFilePermissions.applyOwnerReadWriteOnly(tf);
    }

    public Optional<MemoryItem> get(String id) {
        lock.readLock().lock();
        try {
            for (MemoryItem i : items) if (i.id().equals(id)) return Optional.of(i);
            return Optional.empty();
        } finally { lock.readLock().unlock(); }
    }

    public List<MemoryItem> all() {
        lock.readLock().lock();
        try { return List.copyOf(items); }
        finally { lock.readLock().unlock(); }
    }

    public List<MemoryItem> byScope(String scope) {
        if (scope == null) return all();
        lock.readLock().lock();
        try {
            return items.stream().filter(i -> i.scope().equals(scope)).collect(Collectors.toList());
        } finally { lock.readLock().unlock(); }
    }

    public List<MemoryItem> search(String query) {
        if (query == null || query.isBlank()) return all();
        String q = query.toLowerCase();
        lock.readLock().lock();
        try {
            return items.stream()
                    .filter(i -> i.content().toLowerCase().contains(q)
                            || i.tags().stream().anyMatch(t -> t.toLowerCase().contains(q)))
                    .collect(Collectors.toList());
        } finally { lock.readLock().unlock(); }
    }

    public synchronized boolean update(String id, String content, List<String> tags) {
        lock.writeLock().lock();
        try {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id().equals(id)) {
                    MemoryItem cur = items.get(i);
                    MemoryItem upd = new MemoryItem(
                            cur.id(),
                            content == null ? cur.content() : content,
                            cur.scope(),
                            tags == null ? cur.tags() : List.copyOf(tags),
                            cur.createdAt(),
                            Instant.now(),
                            cur.sensitivity(),
                            cur.accessCount(),
                            Instant.now());
                    items.set(i, upd);
                    persist();
                    return true;
                }
            }
            return false;
        } finally { lock.writeLock().unlock(); }
    }

    public int size() {
        lock.readLock().lock();
        try { return items.size(); }
        finally { lock.readLock().unlock(); }
    }

    public synchronized void clear() {
        lock.writeLock().lock();
        try {
            items.clear();
            persist();
        } finally { lock.writeLock().unlock(); }
    }

    public synchronized void flush() {
        if (dirty) persist();
    }

    private void load() {
        migrateLegacyEntrypoint();
        if (!Files.exists(file)) return;
        try {
            String json = Files.readString(file);
            if (json.isBlank()) return;
            List<MemoryItem> parsed = MAPPER.readValue(json, new TypeReference<>() {});
            items.addAll(parsed);
        } catch (IOException e) {
            // corrupt file: start fresh but keep the original on disk under .bak
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".bak"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {}
            items.clear();
        }
    }

    /**
     * R419h: migrate the legacy layout, where this store lived AT
     * the entrypoint path ({@code MEMORY.md}) — the same file the
     * agent's markdown index uses.
     *
     * <p>The two conventions shared one filename, so whichever
     * wrote last destroyed the other. The entries now live in
     * {@link MemoryPaths#ENTRIES_FILENAME} and the index keeps
     * {@code MEMORY.md}.
     *
     * <p>★ THE MIGRATION IS CONSERVATIVE ★ it moves the old file
     * ONLY when that file actually holds this store's JSON (a JSON
     * array of items). A {@code MEMORY.md} that holds the agent's
     * markdown index — which is what a fresh install has, and what
     * a migrated install will have from now on — does not parse as
     * the store's shape and is therefore left alone.
     */
    private void migrateLegacyEntrypoint() {
        Path parent = file.getParent();
        if (parent == null) return;
        Path legacy = parent.resolve(MemoryPaths.ENTRYPOINT_NAME);
        if (legacy.equals(file)) return;          // already the legacy layout
        if (Files.exists(file)) return;           // the new file wins
        if (!Files.exists(legacy)) return;
        try {
            String json = Files.readString(legacy);
            if (json.isBlank()) return;
            // throws unless the content is this store's shape
            MAPPER.readValue(json, new TypeReference<List<MemoryItem>>() {});
            Files.move(legacy, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            LOG.info("R419h: migrated the legacy memory store {} -> {}",
                    legacy, file);
        } catch (Exception e) {
            // not the store's JSON — it is the agent's index; leave it alone
        }
    }

    private void persist() {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            String json = MAPPER.writeValueAsString(items);
            Files.writeString(file, json, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            // T-507 / design.md §7: 0600 on every persisted
            // memory file. The helper is a no-op on Windows
            // and best-effort on POSIX (logs a warn on
            // failure but never throws — the data is
            // already on disk by this point).
            SecureFilePermissions.applyOwnerReadWriteOnly(file);
            dirty = false;
        } catch (IOException e) {
            // bubble up — caller can decide
            throw new RuntimeException("failed to persist memory: " + e.getMessage(), e);
        }
    }

    public record MemoryItem(
            String id,
            String content,
            String scope,
            List<String> tags,
            Instant createdAt,
            Instant updatedAt,
            Sensitivity sensitivity,
            /**
             * R473: how many times this item was PUT IN FRONT OF the
             * model (a "surfacing"), plus how many times the user read
             * it one item at a time.
             *
             * ★ IT IS NOT AN "ADOPTION" COUNT ★ the model may ignore a
             * surfaced memory entirely; nothing here observes whether
             * the answer used it. The forgetting policy's frequency term
             * wants a cheap, deterministic signal — "this keeps coming
             * up" — and that is what this is. Reading it as "how often
             * the model used this" would be a different measurement,
             * and one nothing in this repository makes.
             */
            long accessCount,
            Instant lastAccessedAt
    ) {
        public MemoryItem {
            Objects.requireNonNull(content, "content");
            if (id == null || id.isBlank()) id = UUID.randomUUID().toString();
            if (scope == null) scope = "user";
            if (tags == null) tags = List.of();
            else tags = List.copyOf(tags);
            if (createdAt == null) createdAt = Instant.now();
            if (updatedAt == null) updatedAt = createdAt;
            if (sensitivity == null) sensitivity = Sensitivity.INTERNAL;
            if (accessCount < 0) accessCount = 0;
            if (lastAccessedAt == null) lastAccessedAt = updatedAt == null ? createdAt : updatedAt;
        }

        // 6-arg compatibility constructor for callers that
        // pre-date the sensitivity / accessCount / lastAccessedAt
        // fields. Marks the entry INTERNAL and accessCount=0.
        public MemoryItem(String id, String content, String scope,
                          List<String> tags, Instant createdAt, Instant updatedAt) {
            this(id, content, scope, tags, createdAt, updatedAt,
                    Sensitivity.INTERNAL, 0L, updatedAt);
        }
    }

    /** returns a snapshot of statistics. */
    public Map<String, Object> stats() {
        lock.readLock().lock();
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("count", items.size());
            Map<String, Integer> byScope = new LinkedHashMap<>();
            for (MemoryItem i : items) {
                byScope.merge(i.scope(), 1, Integer::sum);
            }
            out.put("byScope", byScope);
            return Collections.unmodifiableMap(out);
        } finally { lock.readLock().unlock(); }
    }
}
