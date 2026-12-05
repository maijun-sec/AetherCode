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

package org.aethercode.orchestration.verifier;

import org.aethercode.core.engine.ResponseQualityGate;

import java.util.Objects;
import java.util.Set;

/**
 * R419n (B7): the red-flag gate the ENGINE can obey, backed by
 * {@link RedFlagDetector}.
 *
 * <p>Before this round the detector was a passive inspection tool:
 * the model could call it (via {@code PaperCompatTools}), but
 * nothing in {@code QueryEngine} consulted it — so MAKER's
 * mechanism (throw a malformed response away and resample) did not
 * exist in the engine. This class is the seam: the detector lives
 * here (in {@code aethercode-orchestration}, which sits above
 * {@code aethercode-core}), the engine knows only the
 * {@link ResponseQualityGate} interface.
 *
 * <p><b>Semantics.</b> The gate rejects a response when the detector
 * reports a flag whose RULE NAME is in the reject set. The severity
 * is not consulted: an explicit rule set is an explicit choice.
 *
 * <p><b>★ THE DEFAULT RULE SET ★</b> {@link #DEFAULT_RULES} is
 * deliberately narrower than "every HIGH flag":
 * <ul>
 *   <li>{@code NULL_OUTPUT}, {@code EMPTY} — the model returned
 *       nothing at all. A malformed response by definition.</li>
 *   <li>{@code REPEAT_RUN} — 20 identical characters in a row: the
 *       classic degenerate output (a stuck decoder).</li>
 * </ul>
 *
 * <p><b>★ WHY {@code BRACKET_IMBALANCE} IS NOT IN THE DEFAULT ★</b>
 * the rule counts braces over the WHOLE response, so it fires on
 * ordinary prose ("see (below") and on any code snippet with an
 * unbalanced brace — which is exactly what a model produces when it
 * shows a half-written file. A gate that fires on ordinary answers is
 * worse than no gate: it burns a model call on every turn and, after
 * the resample budget runs out, keeps a response it just called
 * malformed. Installers who want it can name it explicitly:
 * {@code new RedFlagResponseQualityGate(detector,
 * Set.of("EMPTY", "REPEAT_RUN", "BRACKET_IMBALANCE"))}.
 *
 * <p>The MEDIUM rules ({@code TOO_SHORT}, {@code TOO_LONG},
 * {@code CONTRADICTION}) are also left out by default: a short answer
 * ("OK") is not a malformed answer, and a long one is usually a
 * legitimate long answer.
 */
public final class RedFlagResponseQualityGate implements ResponseQualityGate {

    /**
     * The rules that reject unless the installer names another set.
     * All three are HIGH severity AND safe on prose.
     */
    public static final Set<String> DEFAULT_RULES =
            Set.of("NULL_OUTPUT", "EMPTY", "REPEAT_RUN");

    private final RedFlagDetector detector;
    /** the rules that reject. Never null, never empty. */
    private final Set<String> rules;

    public RedFlagResponseQualityGate() {
        this(new RedFlagDetector());
    }

    public RedFlagResponseQualityGate(RedFlagDetector detector) {
        this(detector, DEFAULT_RULES);
    }

    /**
     * @param detector the detector to consult
     * @param rules the rules that reject; {@code null} or empty ⇒
     *   {@link #DEFAULT_RULES}
     */
    public RedFlagResponseQualityGate(RedFlagDetector detector, Set<String> rules) {
        this.detector = Objects.requireNonNull(detector, "detector");
        this.rules = (rules == null || rules.isEmpty()) ? DEFAULT_RULES : Set.copyOf(rules);
    }

    @Override
    public String rejectReason(String responseText) {
        if (responseText == null) return "NULL_OUTPUT: output is null";
        for (RedFlagDetector.RedFlag f : detector.inspect(responseText)) {
            if (!rules.contains(f.rule())) continue;
            return f.rule() + ": " + f.detail();
        }
        return null;
    }

    /** the rule set this gate rejects on. */
    public Set<String> rules() { return rules; }
}
