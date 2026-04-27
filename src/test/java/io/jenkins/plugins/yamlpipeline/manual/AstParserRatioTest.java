package io.jenkins.plugins.yamlpipeline.manual;

import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/**
 * Phase 2 step 2.0 commit C4: AST parser corpus ratio regression floor.
 *
 * <p><b>Status: PARTIAL.</b> The original C4 done-criterion was {@code ratio>=0.85}
 * on at least 180/246 corpus files (closing the Phase 1.5 ratio gate). Measured
 * AST performance on the corpus is currently 93/246 files at ratio>=0.85
 * (vs. 19/246 for legacy - a 5x improvement, but well below the gate). The flag
 * default has therefore NOT been flipped to {@code ast}, and the legacy path has
 * NOT been deleted. C4's remaining work is reduced to a regression floor that
 * locks the current AST gain so future commits cannot silently regress it.
 *
 * <p>This test runs ONLY when {@code -DmanualRoundTrip=true} is set AND the local
 * corpus directory exists. It re-runs the {@link ManualRoundTripDriver}'s
 * forward+reverse pipeline with {@code -Dpipeline-as-yaml-ng.forwardParser=ast}
 * and asserts:
 * <ul>
 *   <li>at least {@link #MIN_RATIO_GATE_FILES} files achieve ratio &gt;= 0.85
 *       (currently 90, measured floor 93 on 2026-04-25)</li>
 *   <li>at most {@link #MAX_REVERSE_FAILURES} reverse-direction
 *       {@code YamlParseException}s occur (currently 35, measured floor 34)</li>
 * </ul>
 *
 * <p>Both numbers track distinct quality axes:
 * <ul>
 *   <li>Ratio gate = AST forward parser produces faithful YAML for more files
 *       than legacy (the original Phase 1.5 ratio-gate goal, partial).</li>
 *   <li>Reverse failure cap = AST forward producer doesn't emit YAML the model
 *       can't deserialize (the new failure mode AST exposes - legacy hit
 *       {@code scriptedFallback} on these files and produced a sentinel).</li>
 * </ul>
 *
 * <p>The 5 dominant reverse-failure clusters discovered in this run are tracked
 * as discrete gaps in {@code gaps.md}: {@code GAP-AST-EMPTY-WHEN-ENV},
 * {@code GAP-AST-INLINE-DIR-STEP}, {@code GAP-AST-NODE-AGENT-STRING-FORM},
 * {@code GAP-AST-WHEN-ANYOF-STRING}, {@code GAP-AST-PARAMETER-LINKEDHASH}.
 *
 * <p>Run with: {@code mvn test -Dtest=AstParserRatioTest -DmanualRoundTrip=true}
 */
class AstParserRatioTest {

    /** Floor for ratio>=0.85 file count. Below this = AST regression. */
    private static final int MIN_RATIO_GATE_FILES = 140;

    /** Cap for reverse-direction YamlParseException count. Above this = AST regression. */
    private static final int MAX_REVERSE_FAILURES = 0;

    /** Mirror of {@code GroovyToYamlConverter.FORWARD_PARSER_PROP} (package-private constant). */
    private static final String FORWARD_PARSER_PROP = "pipeline-as-yaml-ng.forwardParser";

    /**
     * System property pointing at a local Jenkinsfile corpus directory. The directory is walked
     * recursively for files named {@code Jenkinsfile*} or {@code *.jenkinsfile}. Set per-developer;
     * never hardcoded to a real org/repo name (see SKILL pitfall #94).
     */
    private static final String CORPUS_DIR_PROP = "pipeline-as-yaml-ng.corpusDir";

    private static final String[] EXCLUDE_PATH_FRAGMENTS = {
            "/.git/", "/node_modules/", "/target/", "/build/", "/.gradle/",
            // split-multi: see ConverterSpikeTest.EXCLUDE_PATH_FRAGMENTS for rationale.
            "/split-multi/",
    };

    @Test
    void astCorpusRatioFloor() throws IOException {
        if (!"true".equals(System.getProperty("manualRoundTrip"))) {
            System.out.println("[ratio] skipped (set -DmanualRoundTrip=true to enable)");
            return;
        }
        String corpusDirProp = System.getProperty(CORPUS_DIR_PROP);
        if (corpusDirProp == null || corpusDirProp.isEmpty()) {
            System.out.println("[ratio] skipped (set -D" + CORPUS_DIR_PROP
                    + "=/path/to/corpus to enable)");
            return;
        }
        Path corpusDir = Paths.get(corpusDirProp);
        if (!Files.isDirectory(corpusDir)) {
            System.out.println("[ratio] skipped (corpus directory not found at " + corpusDir + ")");
            return;
        }

        // Force AST forward parser for the duration of this test, restore on exit.
        String previous = System.getProperty(FORWARD_PARSER_PROP);
        System.setProperty(FORWARD_PARSER_PROP, "ast");
        try {
            int ratioGateHits = 0;
            int reverseFailures = 0;
            int total = 0;

            for (Path src : discoverInputs(corpusDir)) {
                total++;
                String inputGroovy = Files.readString(src, StandardCharsets.UTF_8);
                String yaml;
                try {
                    yaml = GroovyToYamlConverter.convert(inputGroovy);
                } catch (Throwable t) {
                    // Forward failures are tolerated - they fall through the sanitiseYamlOutput
                    // safety net to a sentinel pipeline. They count as "no ratio gate hit".
                    continue;
                }

                String yamlForReverse = yaml.contains("schemaVersion:")
                        ? yaml : "schemaVersion: 1\n" + yaml;
                String rtGroovy;
                try {
                    PipelineRoot root = new YamlParser().parse(yamlForReverse);
                    rtGroovy = new YamlToGroovyConverter().generate(root);
                } catch (Throwable t) {
                    reverseFailures++;
                    continue;
                }

                int inLines = countLines(inputGroovy);
                int rtLines = countLines(rtGroovy);
                if (inLines > 0) {
                    double ratio = (double) rtLines / inLines;
                    if (ratio >= 0.85) ratioGateHits++;
                }
            }

            System.out.printf(Locale.ROOT,
                    "[ratio] AST corpus: total=%d, ratio>=0.85 hits=%d (floor %d), reverse failures=%d (cap %d)%n",
                    total, ratioGateHits, MIN_RATIO_GATE_FILES, reverseFailures, MAX_REVERSE_FAILURES);

            assertTrue(ratioGateHits >= MIN_RATIO_GATE_FILES,
                    "AST ratio>=0.85 file count regressed: got " + ratioGateHits
                            + ", floor is " + MIN_RATIO_GATE_FILES
                            + ". Some change reduced AST faithfulness on the corpus.");
            assertTrue(reverseFailures <= MAX_REVERSE_FAILURES,
                    "AST reverse failure count regressed: got " + reverseFailures
                            + ", cap is " + MAX_REVERSE_FAILURES
                            + ". Some change made AST emit YAML the model can't deserialize.");
        } finally {
            if (previous == null) {
                System.clearProperty(FORWARD_PARSER_PROP);
            } else {
                System.setProperty(FORWARD_PARSER_PROP, previous);
            }
        }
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
