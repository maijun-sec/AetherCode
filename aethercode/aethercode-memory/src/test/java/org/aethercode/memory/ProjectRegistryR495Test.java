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

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R495: the product's own list of the projects this user worked in.
 */
class ProjectRegistryR495Test {

    @Test
    void aRememberedProjectSurvivesANewRegistry() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Path project = Files.createDirectories(base.resolve("projA"));

        ProjectRegistry first = new ProjectRegistry(base);
        first.remember(project.toString());

        // ★ THE LIST IS A FILE, NOT A SNAPSHOT ★ a new registry over the same
        //   memory base -- which is what a restarted daemon gets -- must read
        //   the project back.
        ProjectRegistry second = new ProjectRegistry(base);
        assertTrue(second.projects().contains(project.toString()),
                "the project must still be known after a restart");
    }

    @Test
    void rememberingTheSameProjectTwiceDoesNotDuplicateIt() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Path project = Files.createDirectories(base.resolve("projA"));

        ProjectRegistry registry = new ProjectRegistry(base);
        registry.remember(project.toString());
        registry.remember(project.toString());

        assertEquals(1, registry.projects().size());
    }

    @Test
    void forgettingRemovesTheProject() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Path project = Files.createDirectories(base.resolve("projA"));

        ProjectRegistry registry = new ProjectRegistry(base);
        registry.remember(project.toString());
        assertTrue(registry.forget(project.toString()));
        assertTrue(registry.projects().isEmpty());
    }

    @Test
    void pruningDropsTheProjectsWhoseDirectoryIsGone() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Path project = Files.createDirectories(base.resolve("projA"));
        Path gone = base.resolve("gone");

        ProjectRegistry registry = new ProjectRegistry(base);
        registry.remember(project.toString());
        registry.remember(gone.toString());

        assertEquals(1, registry.pruneMissing());
        assertTrue(registry.projects().contains(project.toString()));
        assertTrue(registry.projects().stream().noneMatch(p -> p.equals(gone.toString())));
    }

    @Test
    void aBrokenListIsAnEmptyListAndNotACrash() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Files.writeString(base.resolve("projects.json"), "{ this is not json");

        ProjectRegistry registry = new ProjectRegistry(base);

        assertTrue(registry.projects().isEmpty());
    }

    @Test
    void openingAProjectStoreRegistersTheProject() throws Exception {
        Path base = Files.createTempDirectory("project-registry-");
        Path project = Files.createDirectories(base.resolve("projA"));
        SessionMemoryStore sessions = new SessionMemoryStore(base.resolve("sessions.db"));
        ProjectMemoryCompressor compressor =
                new ProjectMemoryCompressor(prompt -> java.util.Optional.empty());

        LayeredMemoryStore store = new LayeredMemoryStore(base, "test-agent", sessions,
                compressor, 50, 10, false);
        store.publicProjectStore(project.toString());

        assertTrue(store.knownProjectCwds().contains(project.toString()),
                "opening a project store is what makes the project known");
    }
}
