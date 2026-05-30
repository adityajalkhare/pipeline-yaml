package io.jenkins.plugins.pipeline.yaml.integration;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.DeclarativeReverseConverter;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Per-bug regression fixtures for Phase 1.5 fixes (plan-phase-1.5-converter-fixes.md).
 *
 * <p>Each test exercises one of the fixes that landed in Phase 1.5. The contract is:
 * (a) forward never throws, (b) the produced YAML parses through {@link YamlParser},
 * (c) reverse produces a non-empty Groovy string. Per-bug invariants are asserted on
 * top of that.
 *
 * <p>These are the irreducible regression contract; the slow 246-file
 * {@code ManualRoundTripDriver} is the broader corpus check.
 */
public class Phase15RegressionTest {

    /** F6 / R5: empty `properties()` preamble must NOT emit a bare `properties:` line. */
    @Test
    public void f06_emptyPropertiesPreamble_doesNotEmitBareKey() throws Exception {
        String groovy = ""
                + "properties([])\n"
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        echo 'x'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertFalse(yaml,
                yaml.lines().anyMatch(l -> l.trim().equals("properties:")));
        // Must still parse cleanly.
        PipelineRoot root = new YamlParser().parse(yaml);
        assertNotNull(root.getPipeline());
    }

    /** F16 / R9: empty `triggers {}` must NOT emit a bare `triggers:` line. */
    @Test
    public void f16_emptyTriggersBlock_doesNotEmitBareKey() throws Exception {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  triggers {}\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        echo 'x'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertFalse(yaml,
                yaml.lines().anyMatch(l -> l.trim().equals("triggers:")));
        PipelineRoot root = new YamlParser().parse(yaml);
        assertNotNull(root.getPipeline());
    }

    /** F7: Groovy `// comments` inside `steps {}` must NOT become bogus YAML steps. */
    @Test
    public void f07_lineCommentInSteps_emittedAsYamlComment() throws Exception {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        // TODO: add validation here\n"
                + "        echo 'hello'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("# TODO: add validation here"));
        // The comment line must NOT appear as a step entry.
        assertFalse(yaml,
                yaml.lines().anyMatch(l -> l.trim().startsWith("- // ")));
        PipelineRoot root = new YamlParser().parse(yaml);
        assertNotNull(root.getPipeline());
    }

    /** F2 / F13: one-line `script { ... }` round-trips as `- script: |` scalar, no R6 crash. */
    @Test
    public void f13_oneLineScriptStep_emittedAsScalarBody() throws Exception {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        script { reloadJenkinsConfig() }\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("- script: |"));
        assertTrue(yaml, yaml.contains("reloadJenkinsConfig()"));
        PipelineRoot root = new YamlParser().parse(yaml);
        String back = new DeclarativeForwardConverter().generate(root);
        assertTrue(back, back.contains("reloadJenkinsConfig()"));
    }

    /** F2 (FULL): multi-line `script {}` with nested closure-call survives via RAW_GROOVY_BODY. */
    @Test
    public void f02_scriptWithNestedClosureCall_preservesBody() throws Exception {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        script {\n"
                + "          withCredentials([string(credentialsId: 'X', variable: 'TOK')]) {\n"
                + "            sh 'echo $TOK'\n"
                + "          }\n"
                + "        }\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        // Unwrapped: withCredentials is a known step, emitted as typed YAML
        assertTrue(yaml, yaml.contains("withCredentials"));
        assertTrue(yaml, yaml.contains("sh"));
        PipelineRoot root = new YamlParser().parse(yaml);
        String back = new DeclarativeForwardConverter().generate(root);
        assertTrue(back, back.contains("withCredentials"));
        assertTrue(back, back.contains("sh 'echo $TOK'"));
    }

    /** F5: multi-line `def NAME = [...]` collection literal captured verbatim. */
    @Test
    public void f05_multilineDefList_capturedVerbatim() throws Exception {
        String groovy = ""
                + "def envMap = [\n"
                + "  'dev'  : 'us-east-1',\n"
                + "  'prod' : 'eu-west-1'\n"
                + "]\n"
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        echo 'x'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        // Forward must NOT collapse RHS to bare "[" string.
        assertFalse(yaml, yaml.contains("envMap: \"[\""));
        assertTrue(yaml, yaml.contains("envMap: |"));
        assertTrue(yaml, yaml.contains("us-east-1"));
        PipelineRoot root = new YamlParser().parse(yaml);
        // Reverse must emit `def envMap = ...` verbatim, not as a string literal.
        String back = new DeclarativeForwardConverter().generate(root);
        assertTrue(back, back.contains("def envMap"));
        assertTrue(back, back.contains("us-east-1"));
    }

    /** F12: scripted-only Jenkinsfile (no pipeline {}) does NOT throw; Phase 2 parses it. */
    @Test
    public void f12_scriptedFile_softFallback_noThrow() throws Exception {
        String groovy = "node('master') {\n  stage('a') { sh 'echo hi' }\n}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        // Phase 2: node() with stages is parsed into scripted: YAML
        assertTrue(yaml, yaml.contains("scripted:") || yaml.contains("__scripted_fallback__"));
        // The output must be valid YAML parseable by YamlParser
        PipelineRoot root = new YamlParser().parse(yaml);
        // Either scripted or fallback pipeline is present
        assertTrue("must have scripted or fallback pipeline",
                root.getScripted() != null || root.getPipeline() != null);
    }

    /** R1: `environment {}` keys preserved in YAML insertion order (no TreeMap). */
    @Test
    public void r01_environmentInsertionOrder_preserved() throws Exception {
        String yaml = ""
                + ""
                + "pipeline:\n"
                + "  agent: { any: true }\n"
                + "  environment:\n"
                + "    FOO: 'abc'\n"
                + "    BAR: \"${FOO}_x\"\n"
                + "    AAA: 'first-alphabetically'\n"
                + "  stages:\n"
                + "    - stage: a\n"
                + "      steps:\n"
                + "        - echo: 'x'\n";
        PipelineRoot root = new YamlParser().parse(yaml);
        String groovy = new DeclarativeForwardConverter().generate(root);
        // FOO must come before BAR (BAR references it via GString).
        int posFoo = groovy.indexOf("FOO");
        int posBar = groovy.indexOf("BAR");
        int posAaa = groovy.indexOf("AAA");
        assertTrue(groovy, posFoo > 0 && posBar > 0 && posAaa > 0);
        assertTrue("FOO should come before BAR (insertion order)", posFoo < posBar);
        // AAA must come LAST (insertion order), not FIRST (alphabetical).
        assertTrue("AAA should come AFTER BAR (insertion order, not alphabetical)",
                posBar < posAaa);
    }

    /**
     * 1.5.9 + indent-parser-fragility documentation: a malformed input MUST never
     * cause forward to throw. The output may still fail downstream parse if the
     * indent-parser produces structurally-valid-but-semantically-wrong YAML; that
     * is a known limitation tracked in the 1.5.9 sentinel gap. The contract here
     * is just "forward never throws" - the runtime YamlParser surfaces a clear
     * error message instead.
     */
    @Test
    public void f14_malformedInput_forwardNeverThrows() throws Exception {
        // Inconsistent indentation (open brace at col 2, close brace at col 4).
        String groovy = ""
                + "pipeline {\n"
                + "  agent {\n"
                + "    any\n"
                + "    }\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        echo 'x'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        // Must NOT throw IllegalArgumentException, NPE, etc.
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertNotNull(yaml);
        assertFalse("forward output must be non-empty", yaml.isBlank());
    }

    /** Sanity: the simplest possible round-trip still works after Phase 1.5 changes. */
    @Test
    public void sanity_minimalPipeline_roundTrips() throws Exception {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('a') {\n"
                + "      steps {\n"
                + "        echo 'hello'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        PipelineRoot root = new YamlParser().parse(yaml);
        String back = new DeclarativeForwardConverter().generate(root);
        assertTrue(back, back.contains("pipeline"));
        assertTrue(back, back.contains("echo"));
        assertTrue(back, back.contains("hello"));
    }

    private static void assertTrue(String msg, boolean cond) {
        org.junit.jupiter.api.Assertions.assertTrue(cond, msg);
    }

    private static void assertFalse(String msg, boolean cond) {
        org.junit.jupiter.api.Assertions.assertFalse(cond, msg);
    }
}
