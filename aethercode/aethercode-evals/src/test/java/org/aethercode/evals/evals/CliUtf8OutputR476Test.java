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

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R476 / B16 -- THE EVAL CLI'S TEXT OUTPUT IS UTF-8, ON EVERY HOST.
 *
 * <p>★ THE DEFECT ★ the JVM builds {@code System.out} in the platform's
 * native charset ({@code stdout.encoding} -- measured on this Windows host:
 * GBK, while {@code file.encoding} is UTF-8, and {@code -Dfile.encoding=UTF-8}
 * does <b>not</b> change stdout). The CLI prints localized content -- the
 * capability category names are Chinese -- so those bytes went out as GBK and
 * a UTF-8 consumer (a pipe, a log, a CI step, a desktop renderer) read
 * mojibake, with nothing in the output saying which encoding it was. The
 * source encoding was never the problem: the class file holds the right
 * bytes. The PRINT step was.
 *
 * <p>★ WHY THE CAPTURE STREAM IS LATIN-1 ★ this is what makes the test bite
 * on EVERY host, not just on the GBK one. The capture stream is created with
 * an explicit {@code ISO-8859-1} charset: it is a byte sink that cannot
 * represent a Chinese character, so an unfixed CLI (which writes through the
 * stream it was handed, in that stream's own charset) turns the name into
 * {@code ?} bytes. A fixed CLI wraps the sink in an explicit UTF-8 stream and
 * the name arrives as its UTF-8 bytes. ⇒ the assertion is therefore about the
 * CLI's own choice, not about the machine the test happens to run on.
 *
 * <p>★ WHAT THE R420k GATE ALREADY COVERS ★ that gate pins the CONTENT of
 * one surface ({@code list tau3}) to be ASCII -- a surface that carries ids,
 * tiers and counts, nothing localized. It says nothing about the encoding of
 * the surfaces that DO carry localized content, which is this row.
 *
 * <p>★ ONE WORD DECIDES WHETHER THIS TEST BITES ★ AssertJ's
 * {@code contains(byte[])} means "contains EACH of these bytes somewhere" --
 * <b>not</b> "contains this byte sequence". A test that says
 * {@code contains(utf8Bytes)} therefore passes even if only ONE of the UTF-8
 * bytes were present, and {@code doesNotContain(gbkBytes)} fails as soon as
 * any single GBK byte appears anywhere. ⇒ the sequence form is
 * {@code containsSequence} / {@code doesNotContainSequence}. ⇒ this file's
 * first version used the wrong one, and it showed up as a FALSE FAILURE on
 * the GBK assertion (the GBK bytes were demonstrably absent, but two of them
 * were present individually) ⇒ ⇒ ⇒ a false failure is the good kind of
 * noise: it made the instrument's semantics visible instead of letting a
 * vacuous assertion pass for a week.
 */
class CliUtf8OutputR476Test {

    @Test
    void theCliWritesItsLocalizedContentAsUtf8Bytes() {
        byte[] bytes = runCli("list", "categories");

        String name = firstLocalizedCategoryName();
        assertThat(name)
                .as("the category list must carry a localized name -- otherwise this "
                        + "test measures nothing")
                .isNotEmpty();

        assertThat(bytes)
                .as("the CLI must write UTF-8 bytes, not the charset of the stream it "
                        + "was handed")
                .containsSequence(name.getBytes(StandardCharsets.UTF_8));

        String decoded = new String(bytes, StandardCharsets.UTF_8);
        assertThat(decoded)
                .as("a UTF-8 consumer must be able to read the output without a single "
                        + "replacement character")
                .doesNotContain("\uFFFD");
        assertThat(decoded).contains(name);
    }

    @Test
    void theBytesAreNotThePlatformsNativeCharset() {
        byte[] bytes = runCli("list", "categories");
        String name = firstLocalizedCategoryName();

        // ★ The two encodings of a Chinese string are DIFFERENT byte sequences,
        // so this assertion is what makes the one above meaningful -- and it
        // holds on every host, because GBK is GBK wherever the test runs.
        if (Charset.isSupported("GBK")) {
            assertThat(indexOf(bytes, name.getBytes(Charset.forName("GBK"))))
                    .as("the CLI must NOT write the platform's GBK bytes")
                    .isEqualTo(-1);
        }
    }

    @Test
    void theJsonSurfaceIsUtf8Too() {
        byte[] bytes = runCli("list", "categories", "--json");
        String name = firstLocalizedCategoryName();
        assertThat(name).isNotEmpty();
        assertThat(bytes).containsSequence(name.getBytes(StandardCharsets.UTF_8));
        assertThat(new String(bytes, StandardCharsets.UTF_8)).doesNotContain("\uFFFD");
    }

    /**
     * Run the CLI's real entry point and return the BYTES it wrote.
     *
     * <p>★ THE ENTRY POINT, NOT A COMMAND ★ {@code Cli.main(String[])} is the
     * seam that decides the encoding; the commands behind it only receive a
     * stream. Driving a command directly (as the R420k gate does) would
     * measure the caller's stream, not the CLI's choice.
     */
    private static byte[] runCli(String... args) {
        PrintStream previous = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            // ★ ISO-8859-1 ON PURPOSE ★ a byte sink that cannot represent the
            // content ⇒ the encoding the CLI chooses is the only variable.
            System.setOut(new PrintStream(buffer, true, StandardCharsets.ISO_8859_1));
            int code = Cli.main(args);
            assertThat(code).as("the CLI must succeed").isEqualTo(0);
        } finally {
            System.setOut(previous);
        }
        return buffer.toByteArray();
    }

    /** The first category name that carries a non-ASCII character. */
    private static String firstLocalizedCategoryName() {
        for (Map<String, Object> row : Cli.listKnownCategories()) {
            Object name = row.get("name");
            if (name == null) continue;
            String text = name.toString();
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) > 127) return text;
            }
        }
        return "";
    }

    /**
     * Index of {@code needle} inside {@code haystack}, or -1.
     *
     * <p>★ WHY NOT THE ASSERTION LIBRARY ★ AssertJ's byte-array assertions
     * speak in "each of these bytes is present somewhere" ({@code contains})
     * or "this exact sequence is present" ({@code containsSequence}) -- and
     * it has no negative form of the latter in this version. The negative
     * check needs the sequence semantics, so it is written out here.
     */
    private static int indexOf(byte[] haystack, byte[] needle) {
        if (needle.length == 0) return 0;
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }
}
