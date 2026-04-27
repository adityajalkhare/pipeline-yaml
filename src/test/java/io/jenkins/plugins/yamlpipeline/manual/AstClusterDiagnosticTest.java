package io.jenkins.plugins.yamlpipeline.manual;

import io.jenkins.plugins.yamlpipeline.definition.YamlParser;
import io.jenkins.plugins.yamlpipeline.converter.GroovyToYamlConverter;
import io.jenkins.plugins.yamlpipeline.converter.YamlToGroovyConverter;
import io.jenkins.plugins.yamlpipeline.model.PipelineRoot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * One-shot diagnostic: walks the corpus with the AST forward parser, classifies every file
 * by outcome (forward fail / reverse fail / low ratio / high ratio), groups failures by message
 * head, and writes the result to {@code target/ast-cluster-diagnostic.txt}.
 *
 * <p>Per SKILL pitfall #86: never count clusters from a static-read of converter code; always
 * re-run the corpus with a diagnostic harness, group by exception-message head, capture one
 * representative input file per cluster, and inspect the actual Groovy source. This test is
 * the diagnostic harness. It is gated on {@code -DmanualRoundTrip=true} so it never runs in CI.
 *
 * <p>Output file format:
 * <pre>
 * SUMMARY: total=N, forwardFail=A, reverseFail=B, lowRatio=C, highRatio=D
 * ===== reverse-failure clusters =====
 * [count] message-head
 *   representative: path/to/Jenkinsfile
 * ===== low-ratio clusters (in vs out lines, file) =====
 * ...
 * </pre>
 */
class AstClusterDiagnosticTest {

    private static final String FORWARD_PARSER_PROP = "pipeline-as-yaml-ng.forwardParser";

    /**
     * System property pointing at a local Jenkinsfile corpus directory. The directory is walked
     * recursively for files named {@code Jenkinsfile*} or {@code *.jenkinsfile}. Set per-developer;
     * never hardcoded to a real org/repo name (see SKILL pitfall #94).
     */
    private static final String CORPUS_DIR_PROP = "pipeline-as-yaml-ng.corpusDir";

    private static final String[] EXCLUDE_PATH_FRAGMENTS = {
            "/.git/", "/node_modules/", "/target/", "/build/", "/.gradle/",
    };

    @Test
    void clusterDiagnostic() throws IOException {
        if (!"true".equals(System.getProperty("manualRoundTrip"))) {
            System.out.println("[diag] skipped (set -DmanualRoundTrip=true to enable)");
            return;
        }
        String corpusDirProp = System.getProperty(CORPUS_DIR_PROP);
        if (corpusDirProp == null || corpusDirProp.isEmpty()) {
            System.out.println("[diag] skipped (set -D" + CORPUS_DIR_PROP
                    + "=/path/to/corpus to enable)");
            return;
        }
        Path corpusDir = Paths.get(corpusDirProp);
        if (!Files.isDirectory(corpusDir)) {
            System.out.println("[diag] skipped (corpus not found at " + corpusDir + ")");
            return;
        }

        String previous = System.getProperty(FORWARD_PARSER_PROP);
        System.setProperty(FORWARD_PARSER_PROP, "ast");

        // cluster-key -> list of file paths
        Map<String, List<Path>> reverseClusters = new LinkedHashMap<>();
        Map<String, List<Path>> forwardClusters = new LinkedHashMap<>();
        Map<String, List<Path>> sentinelClusters = new LinkedHashMap<>();
        // ratio bucket: "0.0-0.2", "0.2-0.4", ... -> count
        Map<String, Integer> ratioBuckets = new TreeMap<>();
        List<String> lowRatioSamples = new ArrayList<>(); // "ratio=X in=Y out=Z file=PATH"
        int total = 0, forwardFail = 0, reverseFail = 0, sentinelFail = 0, ratioGateHits = 0;

        try {
            for (Path src : discoverInputs(corpusDir)) {
                total++;
                String inputGroovy = Files.readString(src, StandardCharsets.UTF_8);

                String yaml;
                try {
                    yaml = GroovyToYamlConverter.convert(inputGroovy);
                } catch (Throwable t) {
                    forwardFail++;
                    forwardClusters.computeIfAbsent(headOf(t), k -> new ArrayList<>()).add(src);
                    continue;
                }

                String yamlForReverse = yaml.contains("schemaVersion:")
                        ? yaml : "schemaVersion: 1\n" + yaml;
                String rtGroovy;
                try {
                    PipelineRoot root = new YamlParser().parse(yamlForReverse);
                    rtGroovy = new YamlToGroovyConverter().generate(root);
                } catch (Throwable t) {
                    reverseFail++;
                    reverseClusters.computeIfAbsent(headOf(t), k -> new ArrayList<>()).add(src);
                    continue;
                }

                // Sentinel detection: if the forward output went through sanitiseYamlOutput's
                // fallback path it carries a "# CONVERSION ERROR: <head>" comment line. Bucket
                // these by the snakeyaml message head so the dominant cluster surfaces clearly.
                if (yaml.contains("__conversion_failed__")) {
                    String sentinelHead = extractSentinelHead(yaml);
                    sentinelClusters.computeIfAbsent(sentinelHead, k -> new ArrayList<>()).add(src);
                    sentinelFail++;
                }

                int inLines = countLines(inputGroovy);
                int rtLines = countLines(rtGroovy);
                if (inLines > 0) {
                    double ratio = (double) rtLines / inLines;
                    String bucket = bucket(ratio);
                    ratioBuckets.merge(bucket, 1, Integer::sum);
                    if (ratio >= 0.85) {
                        ratioGateHits++;
                    } else if (ratio < 0.30 && lowRatioSamples.size() < 40) {
                        lowRatioSamples.add(String.format(Locale.ROOT,
                                "ratio=%.2f in=%d out=%d %s", ratio, inLines, rtLines, src));
                    }
                }
            }
        } finally {
            if (previous == null) System.clearProperty(FORWARD_PARSER_PROP);
            else System.setProperty(FORWARD_PARSER_PROP, previous);
        }

        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT,
                "SUMMARY: total=%d, forwardFail=%d, reverseFail=%d, sentinel=%d, ratio>=0.85=%d%n%n",
                total, forwardFail, reverseFail, sentinelFail, ratioGateHits));

        out.append("===== ratio buckets =====\n");
        for (var e : ratioBuckets.entrySet()) {
            out.append(String.format(Locale.ROOT, "  %s : %d%n", e.getKey(), e.getValue()));
        }
        out.append('\n');

        appendClusterSection(out, "reverse-failure clusters", reverseClusters);
        appendClusterSection(out, "forward-failure clusters", forwardClusters);
        appendClusterSection(out, "sentinel clusters (sanitiseYamlOutput fallback)", sentinelClusters);

        out.append("===== low-ratio (<0.30) sample (max 40) =====\n");
        for (String s : lowRatioSamples) out.append("  ").append(s).append('\n');

        Path outFile = Paths.get("target", "ast-cluster-diagnostic.txt");
        Files.createDirectories(outFile.getParent());
        Files.writeString(outFile, out.toString(), StandardCharsets.UTF_8);
        System.out.println("[diag] wrote " + outFile.toAbsolutePath());
        System.out.println(out);
    }

    private static void appendClusterSection(StringBuilder out, String title,
            Map<String, List<Path>> clusters) {
        out.append("===== ").append(title).append(" (").append(clusters.size()).append(" clusters) =====\n");
        clusters.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()))
                .forEach(e -> {
                    out.append("[").append(e.getValue().size()).append("] ").append(e.getKey()).append('\n');
                    int shown = 0;
                    for (Path p : e.getValue()) {
                        out.append("  - ").append(p).append('\n');
                        if (++shown >= 3) {
                            int rest = e.getValue().size() - shown;
                            if (rest > 0) out.append("  ... +").append(rest).append(" more\n");
                            break;
                        }
                    }
                });
        out.append('\n');
    }

    private static String headOf(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) cur = cur.getCause();
        String msg = cur.getMessage();
        if (msg == null) return cur.getClass().getSimpleName();
        // Strip line/column markers like "[Source: ...]" and "at [Source: ...]"
        int atSrc = msg.indexOf("\n at [Source");
        if (atSrc >= 0) msg = msg.substring(0, atSrc);
        atSrc = msg.indexOf(" at [Source");
        if (atSrc >= 0) msg = msg.substring(0, atSrc);
        // Truncate long values like quoted text
        if (msg.length() > 160) msg = msg.substring(0, 160) + "...";
        return cur.getClass().getSimpleName() + ": " + msg.replace('\n', ' ');
    }

    /**
     * Pulls the snakeyaml exception class+message head out of the
     * "# CONVERSION ERROR:" / "# &lt;Class&gt;: &lt;message&gt;" comment lines that
     * {@code sanitiseYamlOutput} prepends to its sentinel YAML. Returns
     * a stable cluster key (with line/column markers stripped) so files
     * failing for the same structural reason group together.
     */
    private static String extractSentinelHead(String yaml) {
        boolean sawBanner = false;
        for (String line : yaml.split("\\n", -1)) {
            if (line.startsWith("# CONVERSION ERROR:")) {
                sawBanner = true;
                continue;
            }
            if (!sawBanner) continue;
            if (!line.startsWith("# ")) break;
            // First "# <Class>: <msg>" line after the banner is the head.
            String body = line.substring(2).trim();
            if (body.startsWith("Original Groovy")) break;
            int idx = body.indexOf(" at line");
            if (idx >= 0) body = body.substring(0, idx);
            idx = body.indexOf(" in 'reader'");
            if (idx >= 0) body = body.substring(0, idx);
            if (body.length() > 200) body = body.substring(0, 200) + "...";
            return body;
        }
        return "<no sentinel-head comment found>";
    }

    private static String bucket(double r) {
        if (r >= 1.0) return ">=1.00";
        if (r >= 0.85) return "0.85-1.00";
        if (r >= 0.70) return "0.70-0.85";
        if (r >= 0.50) return "0.50-0.70";
        if (r >= 0.30) return "0.30-0.50";
        if (r >= 0.10) return "0.10-0.30";
        return "0.00-0.10";
    }

    private static List<Path> discoverInputs(Path corpusDir) throws IOException {
        List<Path> out = new ArrayList<>();
        Files.walkFileTree(corpusDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String s = dir.toString().replace('\\', '/');
                for (String frag : EXCLUDE_PATH_FRAGMENTS) {
                    if (s.contains(frag)) return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && isJenkinsfile(file)) out.add(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    private static boolean isJenkinsfile(Path p) {
        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.equals("jenkinsfile") || name.startsWith("jenkinsfile") || name.endsWith(".jenkinsfile");
    }

    private static int countLines(String s) {
        if (s == null || s.isEmpty()) return 0;
        int n = 1;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') n++;
        return n;
    }
}
