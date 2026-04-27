package io.jenkins.plugins.yamlpipeline.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import io.jenkins.plugins.yamlpipeline.definition.YamlParser;
import io.jenkins.plugins.yamlpipeline.model.PipelineRoot;
import io.jenkins.plugins.yamlpipeline.model.agent.Agent;

/**
 * Phase 2.0 Phase B (path C) happy-path tests. Sets
 * {@code pipeline-as-yaml-ng.forwardParser=converter} and verifies that
 * {@link GroovyToYamlConverter#convert(String)} dispatches through
 * {@link ModelDefinitionGroovyWalker} into the typed-AST walker, then renders YAML
 * that loads cleanly back through {@link YamlParser}.
 *
 * <p>Coverage subset (matches {@link ConverterModelMapper}):
 * agent any/none/label/node, single stage, multiple stages, sole-arg step,
 * named-arg step, parallel branches.
 *
 * <p>Anything outside this subset falls under
 * {@code GAP-CONVERTER-FORWARD-PARTIAL} and is intentionally not asserted yet.
 */
@WithJenkins
class ConverterForwardParserTest {

    @BeforeEach
    void enableConverterMode() {
        System.setProperty("pipeline-as-yaml-ng.forwardParser", "converter");
    }

    @AfterEach
    void clearConverterMode() {
        System.clearProperty("pipeline-as-yaml-ng.forwardParser");
    }

    @Test
    void agentAny_singleStage_solearg(JenkinsRule rule) {
        String groovy = ""
                + "pipeline {\n"
                + "  agent any\n"
                + "  stages {\n"
                + "    stage('Build') {\n"
                + "      steps {\n"
                + "        sh 'echo hi'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";

        String yaml = GroovyToYamlConverter.convert(groovy);
        PipelineRoot root = parse(yaml);

        assertEquals(Integer.valueOf(1), root.getSchemaVersion());
        assertNotNull(root.getPipeline());
        assertEquals(Agent.Type.ANY, root.getPipeline().getAgent().getType());
        assertEquals(1, root.getPipeline().getStages().size());
        assertEquals("Build", root.getPipeline().getStages().get(0).getName());
        assertEquals(1, root.getPipeline().getStages().get(0).getSteps().size());
    }

    @Test
    void agentLabel_namedArgStep(JenkinsRule rule) {
        String groovy = ""
                + "pipeline {\n"
                + "  agent { label 'linux' }\n"
                + "  stages {\n"
                + "    stage('Test') {\n"
                + "      steps {\n"
                + "        git url: 'https://example.org/repo.git', branch: 'main'\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";

        String yaml = GroovyToYamlConverter.convert(groovy);
        PipelineRoot root = parse(yaml);

        assertEquals(Agent.Type.LABEL, root.getPipeline().getAgent().getType());
        assertEquals("linux", root.getPipeline().getAgent().getLabel());
        assertEquals("Test", root.getPipeline().getStages().get(0).getName());
        assertTrue(yaml.contains("url: ") && yaml.contains("branch: "), "named-args map should appear in YAML, got:\n" + yaml);
    }

    @Test
    void agentNone_parallelBranches(JenkinsRule rule) {
        String groovy = ""
                + "pipeline {\n"
                + "  agent none\n"
                + "  stages {\n"
                + "    stage('Fan-out') {\n"
                + "      parallel {\n"
                + "        stage('A') { steps { sh 'a.sh' } }\n"
                + "        stage('B') { steps { sh 'b.sh' } }\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";

        String yaml = GroovyToYamlConverter.convert(groovy);
        PipelineRoot root = parse(yaml);

        assertEquals(Agent.Type.NONE, root.getPipeline().getAgent().getType());
        assertEquals(1, root.getPipeline().getStages().size());
        assertEquals(2, root.getPipeline().getStages().get(0).getParallel().size());
    }

    @Test
    void scriptedFallback_whenNoPipelineBlock(JenkinsRule rule) {
        // Top-level scripted (no pipeline { ... }) - converter returns null,
        // ModelDefinitionGroovyWalker delegates to scriptedFallback so the corpus
        // driver does not crash.
        String groovy = "node { sh 'hello' }\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml.contains("__scripted_pending_phase_2__"),
                "expected scripted sentinel, got:\n" + yaml);
    }

    /**
     * GAP-CONVERTER-EXEC-EXPR-IN-DIRECTIVE: a non-literal expression in a typed
     * directive arg slot (here, {@code agent { kubernetes { inheritFrom <ternary> } }})
     * must round-trip via the {@code ${{ ... }}} envelope so the reverse path
     * can re-emit it as Groovy source rather than a literal string.
     *
     * <p>Note: upstream {@code Converter.scriptToPipelineDef} returns the
     * placeholder string {@code ${?}} for non-literal expressions inside typed
     * directive args (it does not preserve source text). Recovering the
     * original source ({@code params.executionOS == ...}) requires a parallel
     * Groovy AST walk and is tracked separately. This test asserts the
     * envelope is applied so the reverse path knows the value is an expression
     * (not a literal pod-template name); body source recovery is a follow-up.
     */
    @Test
    void executableExpression_inKubernetesAgentArg_wrappedInEnvelope(JenkinsRule rule) {
        String groovy = ""
                + "pipeline {\n"
                + "  agent {\n"
                + "    kubernetes {\n"
                + "      inheritFrom params.executionOS == 'linux-debian' ? 'web-debian' : 'web-alpine'\n"
                + "    }\n"
                + "  }\n"
                + "  stages {\n"
                + "    stage('Build') { steps { sh 'echo hi' } }\n"
                + "  }\n"
                + "}\n";

        String yaml = GroovyToYamlConverter.convert(groovy);
        PipelineRoot root = parse(yaml);

        assertNotNull(root.getPipeline().getAgent().getKubernetes(),
                "kubernetes agent typed POJO expected, got:\n" + yaml);
        String inheritFrom = root.getPipeline().getAgent().getKubernetes().getInheritFrom();
        assertNotNull(inheritFrom, "inheritFrom should round-trip:\n" + yaml);
        assertTrue(inheritFrom.startsWith("${{") && inheritFrom.endsWith("}}"),
                "non-literal expression should be wrapped in ${{ ... }} envelope, got: " + inheritFrom);
    }

    /**
     * Literal kubernetes inheritFrom should NOT get envelope-wrapped (the
     * envelope is reserved for non-literal Groovy expressions).
     */
    @Test
    void literalString_inKubernetesAgentArg_notWrapped(JenkinsRule rule) {
        String groovy = ""
                + "pipeline {\n"
                + "  agent {\n"
                + "    kubernetes {\n"
                + "      inheritFrom 'web-debian'\n"
                + "    }\n"
                + "  }\n"
                + "  stages {\n"
                + "    stage('Build') { steps { sh 'echo hi' } }\n"
                + "  }\n"
                + "}\n";

        String yaml = GroovyToYamlConverter.convert(groovy);
        PipelineRoot root = parse(yaml);

        String inheritFrom = root.getPipeline().getAgent().getKubernetes().getInheritFrom();
        assertEquals("web-debian", inheritFrom,
                "literal value should pass through unwrapped, got: " + inheritFrom);
    }

    private static PipelineRoot parse(String yaml) {
        try {
            return new YamlParser().parse(yaml);
        } catch (Exception e) {
            throw new AssertionError("YAML emitted by converter path failed to parse:\n" + yaml, e);
        }
    }
}
