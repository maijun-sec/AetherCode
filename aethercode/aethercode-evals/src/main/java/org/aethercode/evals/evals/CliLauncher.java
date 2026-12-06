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

package org.aethercode.evals.evals;

/**
 * R420a: THE JAR'S ENTRY POINT.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ {@link Cli#main(String[])} returns an
 * {@code int} — on purpose, because it is the seam the tests drive and
 * they need the exit code. The JVM launcher, however, only accepts
 * {@code public static void main(String[])}. So a jar whose
 * {@code Main-Class} pointed straight at {@code Cli} would not start:
 * {@code java -jar} answers "找不到主类" and exits 1 — which reads like
 * a broken build, not like a wrong entry point.</p>
 *
 * <p>⇒ The jar launches THIS class. It forwards to the CLI and exits with
 * the CLI's own code, so the distinct exit codes survive into the process
 * status: a CI step can tell "the evaluation failed" (1) from "the
 * upstream harness is not here" (4) from "the arguments were wrong"
 * (2). A launcher that swallowed the code would collapse all three into
 * one, and the distinction is the whole point of the codes.</p>
 */
public final class CliLauncher {

    private CliLauncher() {
    }

    /**
     * Run the eval CLI and exit with its code.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        System.exit(Cli.main(args));
    }
}
