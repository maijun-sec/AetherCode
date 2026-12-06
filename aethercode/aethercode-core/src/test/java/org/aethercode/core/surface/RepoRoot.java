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

package org.aethercode.core.surface;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * R420c: FINDING THE REPOSITORY ROOT, ONCE.
 *
 * <p>★ WHY A SHARED HELPER ★ the gates in this package read files that
 * live <b>outside</b> their own module (the evaluation CLI, the
 * protocol layer, the manifest at the repository root). Each of them
 * needs the same answer — "where is the repository root?" — and each
 * of them used to work it out for itself. Two copies of a rule is two
 * rules that drift, and the repository has already paid for that
 * lesson twice (R415: the "inside the cwd" test was written twice and
 * the copies were not the same rule).
 *
 * <p>★ WHY IT FAILS LOUDLY ★ a gate that cannot find what it reads
 * must <b>fail</b>, not pass quietly: "I looked and there was nothing
 * there" and "there is nothing to look at" are different statements,
 * and only one of them is a green build that means something.
 */
public final class RepoRoot {

    private RepoRoot() {}

    /**
     * The repository root, found by walking up from the working
     * directory.
     *
     * @param marker a file that only the repository root has
     * @return the root directory
     * @throws AssertionError when no directory above the working
     *         directory has the marker
     */
    public static Path find(String marker) {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 8 && dir != null; i++) {
            if (Files.exists(dir.resolve(marker))) return dir;
            dir = dir.getParent();
        }
        throw new AssertionError(
                "the gate must find the REAL repository root — it looked for '" + marker
                        + "' up to 8 levels above " + Path.of("").toAbsolutePath()
                        + " and found nothing, so it would pass vacuously");
    }
}
