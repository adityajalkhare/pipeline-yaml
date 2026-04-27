package io.jenkins.plugins.yamlpipeline.manual;

import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTPipelineDef;
import org.jenkinsci.plugins.pipeline.modeldefinition.parser.Converter;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import io.jenkins.plugins.yamlpipeline.definition.YamlParser;
import io.jenkins.plugins.yamlpipeline.converter.GroovyToYamlConverter;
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

/**
 * Phase 2.0 Phase A spike: validate that {@code pipeline-model-definition}'s
 * {@link Converter#scriptToPipelineDef(String)} parses the corpus successfully so we can
 * adopt it as the forward Groovy-body parser (replacing our hand-rolled
 * {@code LineIndentGroovyWalker} / {@code AstGroovyWalker}).
 *
 * <p>Records: parse-success rate over the corpus, top failure categories, round-trip via
 * {@code toPrettyGroovy()} re-parse identity. Decision gate per the plan:
 * &ge; 99% parse-success on the corpus &rarr; proceed to Phase B.
 *
 * <p>Skipped unless both {@code -DmanualRoundTrip=true} and
 * {@code -Dpipeline-as-yaml-ng.corpusDir=&lt;path&gt;} are set. See SKILL pitfall #94.
 *
 * <p>This test is in the {@code manual/} package because it requires a local corpus and
 * {@link JenkinsRule} startup; it does not run as part of the default {@code mvn test}.
 */
@WithJenkins
class ConverterSpikeTest {

    private static final String CORPUS_DIR_PROP = "pipeline-as-yaml-ng.corpusDir";

    private static final String[] EXCLUDE_PATH_FRAGMENTS = {
            "/.git/", "/node_modules/", "/target/", "/build/", "/.gradle/",
            // split-multi is a developer-local exploded-monorepo workspace; the Jenkinsfiles
            // there are duplicates / partial extracts of files already present elsewhere in
            // the corpus. Always ignored to avoid double-counting and skewing failure stats.
            "/split-multi/",
    };

    @Test
    void converterCorpusSpike(JenkinsRule rule) throws IOException {
        if (!"true".equals(System.getProperty("manualRoundTrip"))) {
            System.out.println("[converter-spike] skipped (set -DmanualRoundTrip=true to enable)");
            return;
        }
        String corpusDirProp = System.getProperty(CORPUS_DIR_PROP);
        if (corpusDirProp == null || corpusDirProp.isEmpty()) {
            System.out.println("[converter-spike] skipped (set -D" + CORPUS_DIR_PROP
                    + "=/path/to/corpus to enable)");
            return;
        }
        Path corpusDir = Paths.get(corpusDirProp);
        if (!Files.isDirectory(corpusDir)) {
            System.out.println("[converter-spike] skipped (corpus directory not found at "
                    + corpusDir + ")");
            return;
        }

        int total = 0;
        int parseOk = 0;
        int prettyOk = 0;
        int reparseIdentical = 0;
        int noPipelineBlock = 0;
        // Phase 2.0 Phase B: fidelity metric. Path C is now the only forward path
        // we plan to ship, so parse % alone is no longer enough. Fidelity counts
        // files for which `forwardParser=converter` produces YAML that loads
        // cleanly back through YamlParser into PipelineRoot. This is the gate
        // for flipping `converter` to default and deleting legacy/ast.
        int fidelityOk = 0;
        Map<String, int[]> fidelityFailures = new LinkedHashMap<>();
        Map<String, String> fidelityFailureSamples = new LinkedHashMap<>();
        YamlParser yamlParser = new YamlParser();

        // Failure category -> (count, first sample relative path).
        Map<String, int[]> failureCounts = new LinkedHashMap<>();
        Map<String, String> failureSamples = new LinkedHashMap<>();
        // Files that parsed but did not round-trip via toPrettyGroovy() -> re-parse.
        List<String> notIdempotent = new ArrayList<>();

        for (Path src : discoverInputs(corpusDir)) {
            total++;
            String inputGroovy = Files.readString(src, StandardCharsets.UTF_8);
            // Normalise CRLF (per SKILL pitfall #97). Pass the FULL Jenkinsfile to
            // Converter -- it walks the AST and finds the `pipeline {}` block itself,
            // tolerating preamble (@Library, def, properties) and trailing helpers.
            String groovy = inputGroovy.replace("\r\n", "\n").replace("\r", "\n");
            if (!groovy.contains("pipeline")) {
                noPipelineBlock++;
                continue;
            }
            ModelASTPipelineDef def;
            try {
                def = Converter.scriptToPipelineDef(groovy);
            } catch (Throwable t) {
                String key = classify(t);
                failureCounts.computeIfAbsent(key, k -> new int[1])[0]++;
                failureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
                continue;
            }
            if (def == null) {
                String key = "null-result";
                failureCounts.computeIfAbsent(key, k -> new int[1])[0]++;
                failureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
                continue;
            }
            parseOk++;

            String pretty;
            try {
                pretty = def.toPrettyGroovy();
            } catch (Throwable t) {
                String key = "toPrettyGroovy:" + classify(t);
                failureCounts.computeIfAbsent(key, k -> new int[1])[0]++;
                failureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
                continue;
            }
            if (pretty == null || pretty.isBlank()) continue;
            prettyOk++;

            // Re-parse the pretty output. If the converter is round-trip stable, the
            // re-parsed AST should be .equals() to the original.
            ModelASTPipelineDef def2;
            try {
                def2 = Converter.scriptToPipelineDef(pretty);
            } catch (Throwable t) {
                String key = "reparse:" + classify(t);
                failureCounts.computeIfAbsent(key, k -> new int[1])[0]++;
                failureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
                continue;
            }
            if (def2 != null) {
                // Source locations differ by definition between original and pretty;
                // strip them before comparing.
                def.removeSourceLocation();
                def2.removeSourceLocation();
                if (def.equals(def2)) {
                    reparseIdentical++;
                } else {
                    notIdempotent.add(corpusDir.relativize(src).toString());
                }
            }

            // ---- Phase B fidelity probe: Converter -> ConverterModelMapper ->
            // ModelDefinitionGroovyWalker emit -> YamlParser.parse. We deliberately
            // re-run convert() under the converter flag rather than calling the
            // package-private mapper directly, to keep this test in `manual/`
            // and exercise the same dispatch real callers will hit.
            String prevForwardParser = System.setProperty(
                    "pipeline-as-yaml-ng.forwardParser", "converter");
            try {
                String yaml = GroovyToYamlConverter.convert(groovy);
                PipelineRoot loaded = yamlParser.parse(yaml);
                // Minimal fidelity check: PipelineRoot is non-null and has a
                // pipeline block (anything else means our handwritten emitter
                // produced YAML that lost the pipeline section entirely).
                if (loaded != null && loaded.getPipeline() != null) {
                    fidelityOk++;
                } else {
                    String key = "fidelity:no-pipeline-after-roundtrip";
                    fidelityFailures.computeIfAbsent(key, k -> new int[1])[0]++;
                    fidelityFailureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
                }
            } catch (Throwable t) {
                String key = "fidelity:" + classify(t);
                fidelityFailures.computeIfAbsent(key, k -> new int[1])[0]++;
                fidelityFailureSamples.putIfAbsent(key, corpusDir.relativize(src).toString());
            } finally {
                if (prevForwardParser == null) {
                    System.clearProperty("pipeline-as-yaml-ng.forwardParser");
                } else {
                    System.setProperty("pipeline-as-yaml-ng.forwardParser", prevForwardParser);
                }
            }
        }

        System.out.println("=== Phase 2.0 Converter Spike Report ===");
        System.out.printf(Locale.ROOT, "Total Jenkinsfiles scanned: %d%n", total);
        System.out.printf(Locale.ROOT, "  no pipeline {} block (skipped): %d%n", noPipelineBlock);
        int eligible = total - noPipelineBlock;
        System.out.printf(Locale.ROOT, "  eligible (have pipeline {}):    %d%n", eligible);
        if (eligible > 0) {
            System.out.printf(Locale.ROOT,
                    "Converter.scriptToPipelineDef ok: %d (%.1f%%)%n",
                    parseOk, 100.0 * parseOk / eligible);
            System.out.printf(Locale.ROOT,
                    "toPrettyGroovy ok:                 %d (%.1f%%)%n",
                    prettyOk, 100.0 * prettyOk / eligible);
            System.out.printf(Locale.ROOT,
                    "re-parse AST identical:            %d (%.1f%% of pretty-ok)%n",
                    reparseIdentical, prettyOk == 0 ? 0.0 : 100.0 * reparseIdentical / prettyOk);
            // Two-metric gate per the plan: fidelity is the gate for shipping
            // path C as the only forward path. Reported alongside parse %.
            System.out.printf(Locale.ROOT,
                    "Phase B fidelity (YAML round-trip): %d (%.1f%% of eligible)%n",
                    fidelityOk, 100.0 * fidelityOk / eligible);
        }
        System.out.println();
        System.out.println("Failure clusters (head -> count, first sample):");
        failureCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                .forEach(e -> System.out.printf(Locale.ROOT,
                        "  %5d  %-120s  %s%n",
                        e.getValue()[0],
                        truncate(e.getKey(), 120),
                        failureSamples.get(e.getKey())));
        if (!notIdempotent.isEmpty()) {
            System.out.println();
            System.out.println("Files where reparse(toPrettyGroovy(parse(x))) != parse(x):");
            int show = Math.min(10, notIdempotent.size());
            for (int i = 0; i < show; i++) System.out.println("  " + notIdempotent.get(i));
            if (notIdempotent.size() > show) {
                System.out.println("  ... (" + (notIdempotent.size() - show) + " more)");
            }
        }
        if (!fidelityFailures.isEmpty()) {
            System.out.println();
            System.out.println("Phase B fidelity failure clusters:");
            fidelityFailures.entrySet().stream()
                    .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                    .forEach(e -> System.out.printf(Locale.ROOT,
                            "  %5d  %-100s  %s%n",
                            e.getValue()[0],
                            truncate(e.getKey(), 100),
                            fidelityFailureSamples.get(e.getKey())));
        }

        // Decision gate: spike is informational. Fail only if EVERY eligible file fails
        // (which would mean the API binding itself is broken, not the corpus quality).
        if (eligible > 0 && parseOk == 0) {
            throw new AssertionError(
                    "Converter.scriptToPipelineDef parsed 0 of " + eligible
                            + " eligible Jenkinsfiles. The dependency may not be on the "
                            + "test classpath, or all corpus files are non-Declarative.");
        }
    }

    private static String classify(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String msg = root.getMessage();
        String cls = root.getClass().getSimpleName();
        if (msg == null) return cls;
        // For Groovy MultipleCompilationErrorsException the first line is just
        // "startup failed:" - the actual diagnostic is on the next non-empty line.
        // Walk lines and keep the first one that's not boilerplate.
        String[] linesArr = msg.split("\n");
        String pick = null;
        for (String l : linesArr) {
            String tr = l.trim();
            if (tr.isEmpty()) continue;
            if (tr.equalsIgnoreCase("startup failed:")) continue;
            if (tr.endsWith(": startup failed:")) continue;
            if (tr.startsWith("at ")) continue;
            pick = tr;
            break;
        }
        if (pick == null) pick = linesArr[0].trim();
        // Strip leading "WorkflowScript: NN: " coordinate prefix.
        pick = pick.replaceFirst("^WorkflowScript:\\s*\\d+:\\s*", "");
        // Strip trailing " @ line N, column M." style coordinates.
        pick = pick.replaceAll("@ line \\d+, column \\d+.*$", "@ line N, column N").trim();
        if (pick.length() > 140) pick = pick.substring(0, 140);
        return cls + ": " + pick;
    }

    private static String truncate(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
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
        // Standard Jenkinsfile naming.
        if (name.equals("jenkinsfile") || name.startsWith("jenkinsfile") || name.endsWith(".jenkinsfile")) {
            return true;
        }
        // Local manualtestdata convention: each `Jenkinsfile<Name>/` dir holds
        // `input.groovy` (the source) plus `intermediate.yaml` / `rt-output.groovy`.
        // Walk only the input file to avoid double-counting.
        return name.equals("input.groovy");
    }
}
