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

package org.aethercode.core.tool;

import java.util.Map;

/**
 * R505: THE VOCABULARY OF A WRITE IS ONE PLACE.
 *
 * <p>A write call says what it wants with ONE parameter.  The product used
 * to say it with two: the write TOOL reads {@code mode} (the values
 * {@code overwrite} / {@code append}, since R720), while the pre-tool guard
 * that stands in front of it read a boolean {@code overwrite} that the
 * tool's schema never declared.
 *
 * <p>Two copies of one fact drift, and this pair drifted in the direction
 * that reaches the model: the guard's refusal message taught a parameter the
 * tool did not read, so the "correct" retry could not reach the state the
 * message promised -- and the one message served both intents, so a model
 * that meant to APPEND was told how to OVERWRITE.
 *
 * <p>⇒ The key and the values live here, and both readers read them.
 */
public final class WriteMode {

    private WriteMode() {}

    /** The parameter name every write call uses. */
    public static final String KEY = "mode";

    /** Truncate and replace the target. */
    public static final String OVERWRITE = "overwrite";

    /** Add to the end of the target, keeping the existing bytes. */
    public static final String APPEND = "append";

    /**
     * What a write call is asking for, read the way the TOOL reads it.
     *
     * <p>★ THE DEFAULT IS A TRUNCATION ★ the tool's schema defaults
     * {@code mode} to {@code overwrite}, so a call with no mode at all is a
     * destructive one that was never acknowledged.
     */
    public enum Intent {
        /** {@code mode="overwrite"} -- the truncation was acknowledged. */
        ACKNOWLEDGED_OVERWRITE,
        /** {@code mode="append"} -- nothing is destroyed. */
        APPEND,
        /** No mode, or an unknown one -- destructive, and unacknowledged. */
        UNACKNOWLEDGED_OVERWRITE
    }

    /**
     * Read the intent of a write call.
     *
     * @param input the tool input, may be null
     * @return the intent, never null
     */
    public static Intent intent(Map<String, Object> input) {
        if (input == null) return Intent.UNACKNOWLEDGED_OVERWRITE;
        Object v = input.get(KEY);
        String mode = v == null ? null : v.toString().trim();
        if (APPEND.equals(mode)) return Intent.APPEND;
        if (OVERWRITE.equals(mode)) return Intent.ACKNOWLEDGED_OVERWRITE;
        return Intent.UNACKNOWLEDGED_OVERWRITE;
    }
}
