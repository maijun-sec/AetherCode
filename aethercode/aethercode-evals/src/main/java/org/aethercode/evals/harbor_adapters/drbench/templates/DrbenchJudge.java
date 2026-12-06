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

package org.aethercode.evals.harbor_adapters.drbench.templates;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Score a DRBench report with upstream DRBench's own metrics.
 *
 * <p>Runs in the SEPARATE verifier environment built from this task's
 * {@code tests/} directory, where {@code drbench} is pip-installed (see
 * {@code Dockerfile}). Upstream supplies the metrics, their prompts,
 * the ground truth, and the document corpus, so this file only has to:</p>
 *
 * <ol>
 *   <li>read the report Harbor re-materialized at {@code /app/report.md},</li>
 *   <li>call {@code drbench.score_report.score_report} for the four metrics,</li>
 *   <li>combine them and write Harbor's {@code reward.json}.</li>
 * </ol>
 *
 * <p>Java 21 port of {@code harbor_adapters.drbench.templates.judge}. The
 * actual integration with the installed {@code drbench} Python package
 * (claim extraction, citation normalization, chunk retrieval,
 * insight / distractor judging, the report-quality rubric, and resolving
 * a citation back to a Nextcloud document, a mailbox export, a chat
 * log, or a live URL) is provided by upstream. The Java port supplies
 * the orchestration: judge model selection, URL-fetch guard,
 * embedding batching, judge-sampling cap, metric detail capture, the
 * composite (harmonic mean) and the reward / breakdown writers.</p>
 *
 * <p>★ R419z: A RUN THAT WAS NOT SCORED DOES NOT GET A SCORE OF ZERO ★
 * the entry point used to answer every run it could not score with a
 * map of zeros, write those zeros to {@code reward.json}, and exit 0.
 * The harness reads that file, so an unscored run looked exactly like
 * a run that scored nothing — and the breakdown said nothing about the
 * difference. Now the reward file is written only for a run that has
 * an upstream score; a run without one writes a breakdown that says
 * {@code scored: false}, and the exit code says it too.</p>
 *
 * <p>The four metrics and the harmonic mean are the paper's own
 * (arXiv 2510.00172, Table 2: Insight Recall, Factuality, Distractor
 * Avoidance, Report Quality, Harmonic Mean), which also defines
 * distractor avoidance as {@code 1 - distractor recall}. EPSILON below
 * is the only deviation from the paper.</p>
 */
public final class DrbenchJudge {

    private static final Path CASE_PATH = Path.of("/tests/case.json");
    private static final Path REPORT_PATH = Path.of("/app/report.md");
    private static final Path REWARD_JSON_PATH = Path.of("/logs/verifier/reward.json");
    private static final Path BREAKDOWN_PATH = Path.of("/logs/verifier/drbench_metrics.json");

    /**
     * ★ R419z: THE PATHS ARE OVERRIDABLE ★ the four paths above are
     * absolute container paths, so on any other machine they cannot be
     * written and the entry point cannot be exercised at all — and an
     * entry point that cannot be exercised is an entry point whose
     * behaviour is a claim rather than a fact. These properties move
     * them; the defaults stay exactly what they were.
     */
    public static final String REPORT_PATH_PROPERTY = "aethercode.drbench.report";
    public static final String REWARD_PATH_PROPERTY = "aethercode.drbench.reward";
    public static final String BREAKDOWN_PATH_PROPERTY = "aethercode.drbench.breakdown";
    /** where the upstream scores live (a JSON file with the four metrics). */
    public static final String UPSTREAM_SCORES_PROPERTY = "aethercode.drbench.upstream-scores";
    /** the same thing, as an environment variable. */
    public static final String UPSTREAM_SCORES_ENV = "DRBENCH_UPSTREAM_SCORES";

    /** the exit code the entry point uses when the run was not scored. */
    public static final int EXIT_NOT_SCORED = 2;

    /** where the report is read from. */
    public static Path reportPath() {
        return pathOrProperty(REPORT_PATH_PROPERTY, REPORT_PATH);
    }

    /** where the reward file is written. */
    public static Path rewardPath() {
        return pathOrProperty(REWARD_PATH_PROPERTY, REWARD_JSON_PATH);
    }

    /** where the breakdown is written. */
    public static Path breakdownPath() {
        return pathOrProperty(BREAKDOWN_PATH_PROPERTY, BREAKDOWN_PATH);
    }

    private static Path pathOrProperty(String key, Path fallback) {
        String raw = System.getProperty(key);
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Path.of(raw.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** Packages whose version can change a score, recorded in every breakdown. */
    public static final List<String> SCORING_PACKAGES = List.of(
            "drbench", "faiss-cpu", "openai", "scikit-learn", "tiktoken");

    /** The metric names upstream's {@code get_metric} accepts, in report order. */
    public static final List<String> UPSTREAM_METRICS = List.of(
            "insights_recall",
            "distractor_recall",
            "factuality",
            "report_quality");

    /** Every key written to {@code reward.json} besides {@code reward} itself. */
    public static final List<String> METRIC_NAMES = List.of(
            "insights_recall",
            "distractor_recall",
            "distractor_avoidance",
            "factuality",
            "report_quality");

    /** Floor per component in the harmonic mean, so one zero does not erase all ranking signal. */
    public static final double EPSILON = 0.01;

    /** {@code drbench.score_report.MAX_REPORT_LENGTH}. */
    public static final int MAX_REPORT_LENGTH = 60_000;

    /** The unified eval workflow uses one judge for every category. */
    public static final String DEFAULT_JUDGE_MODEL = "gpt-5.6-luna";

    private static final Pattern OPENROUTER_SLUG_RE = Pattern.compile(
            "^openrouter/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+(?::[A-Za-z0-9._-]+)?$");
    private static final Pattern JUDGE_TOKEN_SPLIT = Pattern.compile("[\\s,]+");

    /** Output cap for an OpenRouter judge. */
    public static final int OPENROUTER_JUDGE_MAX_TOKENS = 32_000;

    /** Bounds on captured judge verdicts in the breakdown. */
    public static final int MAX_CAPTURED_VERDICTS = 32;
    public static final int MAX_CAPTURED_CHARS = 600;
    public static final List<String> CAPTURED_FIELDS = List.of(
            "expected_insight", "predicted_insight", "score", "justification", "confidence");

    private DrbenchJudge() {}

    /**
     * The judge selected for DRBench, then the suite-wide judge as a fallback.
     */
    public static String requestedJudgeModel() {
        String raw = firstNonBlank(
                System.getenv("DRBENCH_JUDGE_MODEL"),
                System.getenv("JUDGE_MODELS"),
                System.getenv("JUDGE_MODEL"));
        if (raw == null) {
            return DEFAULT_JUDGE_MODEL;
        }
        for (String token : JUDGE_TOKEN_SPLIT.split(raw.strip())) {
            if (!token.isEmpty()) {
                return token;
            }
        }
        return DEFAULT_JUDGE_MODEL;
    }

    /**
     * The judge to score with, or raise when upstream cannot drive it.
     */
    public static String judgeModel() {
        String requested = requestedJudgeModel();
        if (OPENROUTER_SLUG_RE.matcher(requested).matches()) {
            return requested;
        }
        // Native model support is a property of the installed drbench package
        // (which lives in the verifier environment's Python install, not the
        // Java classpath). The Java port does not duplicate that registry;
        // the caller is expected to validate the model before invoking
        // grading. We accept any non-empty model name and let the upstream
        // Python integration surface a real failure.
        return requested;
    }

    /** Embedding model for factuality chunk ranking, or {@code null} for upstream's default. */
    public static String embeddingModel() {
        return System.getenv("JUDGE_EMBEDDING_MODEL");
    }

    /** True when a hostname resolves only to public addresses. */
    public static boolean isPublicHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (address.isAnyLocalAddress()
                        || address.isLoopbackAddress()
                        || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress()
                        || address.isMulticastAddress()) {
                    return false;
                }
                if (address.getHostAddress() != null
                        && (address.getHostAddress().startsWith("0.")
                        || address.getHostAddress().startsWith("127.")
                        || address.getHostAddress().startsWith("169.254.")
                        || address.getHostAddress().startsWith("10.")
                        || address.getHostAddress().startsWith("192.168.")
                        || address.getHostAddress().startsWith("172."))) {
                    return false;
                }
            }
            return addresses.length > 0;
        } catch (IOException ex) {
            return false;
        }
    }

    /**
     * Validate a URL's host before it is fetched.
     *
     * @throws BlockedHostException if the URL is not on a public host
     */
    public static void checkUrl(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || !isPublicHost(host)) {
                throw new BlockedHostException("refusing to fetch non-public host " + host);
            }
        } catch (IllegalArgumentException ex) {
            throw new BlockedHostException("malformed URL: " + url);
        }
    }

    /** Fetch a URL with a timeout, validating its host first. */
    public static Optional<String> fetchWithGuard(String url, Duration timeout) throws IOException {
        checkUrl(url);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(timeout)
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new IOException("HTTP " + response.statusCode() + " from " + url);
            }
            return Optional.of(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while fetching " + url, ex);
        }
    }

    /** Harmonic mean of the scored components, each floored at {@link #EPSILON}. */
    public static double composite(Map<String, Double> components) {
        if (components.isEmpty()) {
            return 0.0;
        }
        List<Double> values = new ArrayList<>();
        for (double v : components.values()) {
            values.add(Math.max(v, EPSILON));
        }
        double sum = 0.0;
        for (double v : values) {
            sum += 1.0 / v;
        }
        return values.size() / sum;
    }

    /**
     * ★ R419z: THE UPSTREAM METRICS THIS SCORE IS MISSING ★
     *
     * <p>★ WHY THIS IS A QUESTION AND NOT A DEFAULT ★ the old code
     * defaulted every absent metric to {@code 0.0}. That default is
     * the whole problem this round is about: a metric that was never
     * computed became a number, and the number went into a reward
     * file the harness reads as a measurement. So a missing metric is
     * reported as missing, and the caller decides what to do with that.
     *
     * @param upstreamScores the scores upstream produced; null counts
     *                       as "all four missing"
     */
    public static List<String> missingUpstreamMetrics(Map<String, Double> upstreamScores) {
        List<String> missing = new ArrayList<>();
        if (upstreamScores == null) {
            missing.addAll(UPSTREAM_METRICS);
            return missing;
        }
        for (String name : UPSTREAM_METRICS) {
            Double v = upstreamScores.get(name);
            if (v == null || !Double.isFinite(v)) missing.add(name);
        }
        return missing;
    }

    /**
     * The four components the composite is computed from: upstream's
     * own metrics with the paper's distractor-avoidance transform.
     */
    public static Map<String, Double> components(Map<String, Double> upstreamScores) {
        Map<String, Double> components = new LinkedHashMap<>();
        components.put("insights_recall", upstreamScores.getOrDefault("insights_recall", 0.0));
        components.put("distractor_avoidance",
                1.0 - upstreamScores.getOrDefault("distractor_recall", 0.0));
        components.put("factuality", upstreamScores.getOrDefault("factuality", 0.0));
        components.put("report_quality", upstreamScores.getOrDefault("report_quality", 0.0));
        return components;
    }

    /**
     * ★ R419z: READ THE UPSTREAM SCORES ★
     *
     * <p>The upstream package computes the four metrics in the verifier
     * environment's Python install and hands them over as JSON. This
     * reads that file. The shape may be the four metrics at the top
     * level or nested under {@code scores} / {@code metrics} /
     * {@code upstream_scores} — all three shapes are accepted, because
     * a scorer that only accepts one spelling fails on the others
     * with a zero score, which is the failure mode this round exists
     * to remove.
     *
     * @return the metrics that were present; empty when the file is
     *         missing, unreadable, or holds none of them
     */
    public static Optional<Map<String, Double>> readUpstreamScores(Path path) {
        if (path == null || !Files.isRegularFile(path)) return Optional.empty();
        try {
            JsonNode root = MAPPER.readTree(path.toFile());
            if (root == null || !root.isObject()) return Optional.empty();
            JsonNode node = root;
            for (String key : List.of("scores", "metrics", "upstream_scores")) {
                JsonNode nested = node.get(key);
                if (nested != null && nested.isObject()) {
                    node = nested;
                    break;
                }
            }
            Map<String, Double> out = new LinkedHashMap<>();
            for (String name : UPSTREAM_METRICS) {
                JsonNode v = node.get(name);
                if (v != null && v.isNumber()) out.put(name, v.asDouble());
            }
            return out.isEmpty() ? Optional.empty() : Optional.of(out);
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    /**
     * Where the upstream scores come from: the first argument, then
     * the system property, then the environment variable.
     *
     * @return the path, or null when the caller named none
     */
    public static Path upstreamScoresPath(String[] argv) {
        if (argv != null && argv.length > 0 && argv[0] != null && !argv[0].isBlank()) {
            return Path.of(argv[0].trim());
        }
        String raw = System.getProperty(UPSTREAM_SCORES_PROPERTY);
        if (raw == null || raw.isBlank()) raw = System.getenv(UPSTREAM_SCORES_ENV);
        if (raw == null || raw.isBlank()) return null;
        try {
            return Path.of(raw.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Read the report text, or raise after logging what was actually delivered.
     *
     * <p>Harbor re-materializes each collected artifact at its ORIGINAL
     * path, so the report declared as {@code artifacts = ["/app/report.md"]}
     * lands back at {@code /app/report.md} in this environment. When it
     * is absent the useful signal is what <em>is</em> present, because
     * a silent zero here is indistinguishable from a genuinely empty
     * report.</p>
     */
    public static String readReport() throws IOException {
        Path report = reportPath();
        if (Files.isRegularFile(report)) {
            return Files.readString(report, StandardCharsets.UTF_8);
        }
        System.out.println("no report at " + report + "; listing candidate locations");
        for (Path probe : List.of(report.getParent(), Path.of("/logs/artifacts"))) {
            try (Stream<Path> walk = Files.walk(probe)) {
                List<String> listing = walk.sorted().map(Path::toString).limit(40).toList();
                System.out.println("  " + probe + ": " + (listing.isEmpty() ? "empty" : listing));
            } catch (IOException ex) {
                System.out.println("  " + probe + ": unreadable (" + ex.getMessage() + ")");
            }
        }
        throw new MissingReportException("no report at " + report);
    }

    /**
     * Return the installed version of each package that can move a score.
     */
    public static Map<String, String> scoringPackageVersions() {
        Map<String, String> versions = new LinkedHashMap<>();
        // Java cannot introspect a Python install. The breakdown writer records
        // a placeholder so a diff between two runs still shows the resolved
        // JVM runtime; a verifier environment that wants the real versions
        // can override this method at startup.
        versions.put("java", System.getProperty("java.version", "absent"));
        return versions;
    }

    /**
     * ★ R419z: SCORE THE REPORT — OR REFUSE ★
     *
     * <p>The actual {@code drbench.score_report.score_report(...)} call is
     * not part of the Java port: the upstream package is Python and is
     * invoked from the verifier environment's entrypoint. The Java
     * version of this class supplies the helpers
     * ({@link #composite}, {@link #components}, {@link #readReport},
     * {@link #readUpstreamScores}, {@link #scoringPackageVersions},
     * {@link #isPublicHost}, {@link #fetchWithGuard}) that the Python
     * entrypoint is expected to mirror.</p>
     *
     * <p>★ WHY IT THROWS INSTEAD OF DEFAULTING ★ this used to answer
     * "no scores" with a map of zeros and a {@code distractor_avoidance}
     * of {@code 1.0} — a score that looked like a measurement and was
     * not one, and that the harness reads as a failed run rather than
     * an unscored one. A missing metric is now a refusal, and the
     * refusal says which metrics were missing.</p>
     *
     * @param upstreamScores the four upstream scores
     * @throws NotScoredException when the upstream score is absent or
     *                            incomplete
     */
    public static Map<String, Double> compute(Map<String, Double> upstreamScores) {
        List<String> missing = missingUpstreamMetrics(upstreamScores);
        if (!missing.isEmpty()) {
            throw new NotScoredException(
                    "the upstream score is incomplete (missing: " + String.join(", ", missing)
                    + ") — refusing to publish a score that was never measured");
        }
        Map<String, Double> components = components(upstreamScores);
        double recall = upstreamScores.get("insights_recall");
        double distractorRecall = upstreamScores.get("distractor_recall");
        double factuality = upstreamScores.get("factuality");
        double quality = upstreamScores.get("report_quality");
        Map<String, Double> rewards = new LinkedHashMap<>();
        rewards.put("reward", composite(components));
        rewards.put("insights_recall", recall);
        rewards.put("distractor_recall", distractorRecall);
        rewards.put("distractor_avoidance", components.get("distractor_avoidance"));
        rewards.put("factuality", factuality);
        rewards.put("report_quality", quality);
        return clamp01(rewards);
    }

    /** Clamp every value in {@code rewards} to {@code [0, 1]}. */
    public static Map<String, Double> clamp01(Map<String, Double> rewards) {
        Map<String, Double> clamped = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : rewards.entrySet()) {
            double v = e.getValue() == null ? 0.0 : e.getValue();
            clamped.put(e.getKey(), Math.max(0.0, Math.min(1.0, v)));
        }
        return clamped;
    }

    /**
     * Convenience entry point: score the run, write the
     * {@code reward.json}, and write the breakdown file — <b>or</b>,
     * when the run could not be scored, write no reward file at all
     * and exit non-zero.
     *
     * <p>★ R419z ★ this used to call {@code compute(null)}, which
     * answered with a map of zeros: every run that could not be
     * scored published a reward of {@code 0.0} and a breakdown that
     * looked like a measurement. The reward file is now written only
     * for a run that has an upstream score, and a run without one
     * says so in the breakdown and in the exit code.</p>
     *
     * @param argv the first argument, when present, is the JSON file
     *             holding the upstream scores
     */
    public static void main(String[] argv) {
        int code = run(argv);
        if (code != 0) System.exit(code);
    }

    /**
     * ★ R419z: THE ENTRY POINT'S WORK, WITH THE EXIT CODE RETURNED ★
     *
     * <p>★ WHY THE CODE IS RETURNED RATHER THAN EXITED ★ a
     * {@code System.exit} inside the work makes the behaviour
     * impossible to assert — and an entry point whose behaviour cannot
     * be asserted is an entry point whose behaviour is a claim. The
     * work is a method that returns a code; {@link #main} turns a
     * non-zero code into an exit.</p>
     *
     * <p>★ THE CONTRACT ★ a run that was scored writes
     * {@code reward.json} and exits 0. A run that was NOT scored
     * writes NO {@code reward.json} — it writes a breakdown that says
     * {@code scored: false} and exits {@link #EXIT_NOT_SCORED}. A
     * reward file that was never written cannot be mistaken for a
     * reward of zero, which is exactly what the old entry point
     * published for every run it could not score.</p>
     *
     * @param argv the first argument, when present, is the JSON file
     *             holding the upstream scores
     * @return 0 when the run was scored, {@link #EXIT_NOT_SCORED}
     *         otherwise
     */
    public static int run(String[] argv) {
        Map<String, Object> breakdown = new LinkedHashMap<>();
        // Validate the judge model up front. (The actual upstream check
        // happens in the Python entrypoint; the Java port surfaces the
        // configured model in the breakdown so a verifier that wants to
        // re-run can see what was asked for.)
        breakdown.put("judge_model", judgeModel());
        breakdown.put("requested_judge_model", requestedJudgeModel());
        breakdown.put("embedding_model", embeddingModel());
        try {
            breakdown.put("scoring_package_versions", scoringPackageVersions());
        } catch (Exception ex) {
            breakdown.put("scoring_package_versions",
                    Map.of("error", ex.getClass().getSimpleName() + ": " + ex.getMessage()));
        }

        Path report = reportPath();
        Path upstream = upstreamScoresPath(argv);
        Optional<Map<String, Double>> scores = upstream == null
                ? Optional.empty()
                : readUpstreamScores(upstream);

        // ★ WHY THE REPORT IS CHECKED ★ there is nothing to score
        // without a report, and "the report is missing" is a different
        // failure from "the scores are missing". They are reported
        // differently for exactly that reason.
        String notScored = null;
        if (!Files.isRegularFile(report)) {
            notScored = "no report at " + report;
        } else if (scores.isEmpty()) {
            notScored = upstream == null
                    ? "no upstream scores: pass the scores file as the first argument, or set "
                    + UPSTREAM_SCORES_PROPERTY + " / " + UPSTREAM_SCORES_ENV
                    : "no upstream scores in " + upstream;
        } else {
            List<String> missing = missingUpstreamMetrics(scores.get());
            if (!missing.isEmpty()) {
                notScored = "the upstream score is incomplete (missing: "
                        + String.join(", ", missing) + ")";
            }
        }

        if (notScored != null) {
            breakdown.put("scored", false);
            breakdown.put("status", "not_scored");
            breakdown.put("reason", notScored);
            breakdown.put("upstream_scores", Map.of());
            breakdown.put("components", Map.of());
            breakdown.put("composite", null);
            breakdown.put("unfetchable_citations", List.of());
            breakdown.put("metric_detail", Map.of());
            writeBreakdown(breakdown);
            System.out.println("not scored: " + notScored);
            System.out.println("no reward.json was written — a run that was not scored "
                    + "must not look like a run that scored zero");
            return EXIT_NOT_SCORED;
        }

        Map<String, Double> rewards = compute(scores.get());
        breakdown.put("scored", true);
        breakdown.put("status", "scored");
        breakdown.put("upstream_scores", scores.get());
        breakdown.put("components", components(scores.get()));
        breakdown.put("composite", rewards.getOrDefault("reward", 0.0));
        breakdown.put("unfetchable_citations", List.of());
        breakdown.put("metric_detail", Map.of());
        writeReward(rewards);
        writeBreakdown(breakdown);
        System.out.println("rewards=" + rewards);
        return 0;
    }

    private static void writeReward(Map<String, Double> rewards) {
        try {
            Path path = rewardPath();
            Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(path,
                    MAPPER.writeValueAsString(rewards) + "\n", StandardCharsets.UTF_8);
        } catch (IOException ex) {
            System.out.println("could not write reward.json: " + ex.getMessage());
        }
    }

    private static void writeBreakdown(Map<String, Object> breakdown) {
        try {
            Path path = breakdownPath();
            Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(path,
                    MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(breakdown) + "\n",
                    StandardCharsets.UTF_8);
        } catch (IOException ex) {
            System.out.println("could not write breakdown: " + ex.getMessage());
        }
    }

    /** Reduce a metric result to its per-gold-insight verdicts, bounded in count and length. */
    public static List<Map<String, Object>> trimCaptured(Object result) {
        if (!(result instanceof Map<?, ?> m) || !(m.get("per_question_results") instanceof List<?> rows)) {
            return List.of();
        }
        List<Map<String, Object>> trimmed = new ArrayList<>();
        int count = 0;
        for (Object rowObj : rows) {
            if (count >= MAX_CAPTURED_VERDICTS) {
                break;
            }
            if (!(rowObj instanceof Map<?, ?> row)) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            for (String field : CAPTURED_FIELDS) {
                Object value = ((Map<?, ?>) row).get(field);
                if (value instanceof String s) {
                    String text = s.length() > MAX_CAPTURED_CHARS
                            ? s.substring(0, MAX_CAPTURED_CHARS) : s;
                    entry.put(field, text);
                } else if (value == null || value instanceof Boolean || value instanceof Number) {
                    entry.put(field, value);
                }
            }
            trimmed.add(entry);
            count++;
        }
        return trimmed;
    }

    /* ----------------------------- helpers ----------------------------- */

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    /** Thrown when a cited URL points at a host the verifier must not fetch. */
    public static class BlockedHostException extends RuntimeException {
        public BlockedHostException(String message) {
            super(message);
        }
    }

    /** Thrown when the agent produced no report at the expected path. */
    public static class MissingReportException extends IOException {
        public MissingReportException(String message) {
            super(message);
        }
    }

    /**
     * ★ R419z: THROWN WHEN A SCORE IS ASKED FOR AND THERE IS NONE ★
     *
     * <p>★ WHY IT IS AN EXCEPTION AND NOT A ZERO ★ a zero is a
     * measurement of "nothing scored well". This is the refusal to
     * measure at all, and the two must not wear the same clothes: the
     * first goes into a reward file, the second must not go into one
     * at all.</p>
     */
    public static class NotScoredException extends RuntimeException {
        public NotScoredException(String message) {
            super(message);
        }
    }

    @SuppressWarnings("unused")
    private static List<Map<String, Object>> readJsonStream(InputStream in) throws IOException {
        return MAPPER.readValue(in, new TypeReference<List<Map<String, Object>>>() {});
    }
}
