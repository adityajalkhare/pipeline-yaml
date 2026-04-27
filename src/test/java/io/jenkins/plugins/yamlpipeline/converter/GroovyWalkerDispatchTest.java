package io.jenkins.plugins.yamlpipeline.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Phase 2 step 2.0 commit C1: forward-parser dispatch wiring.
 *
 * <p>Asserts the {@code -Dpipeline-as-yaml-ng.forwardParser} system property
 * routes to the right {@link GroovyWalker} implementation. Real AST-walker
 * behavior tests land in C2 ({@code AstParserParityTest}).
 */
class ForwardParserDispatchTest {

    private String previousValue;

    @AfterEach
    void restoreProperty() {
        if (previousValue == null) {
            System.clearProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
        } else {
            System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, previousValue);
        }
    }

    private void setProp(String value) {
        previousValue = System.getProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
        if (value == null) {
            System.clearProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP);
        } else {
            System.setProperty(GroovyToYamlConverter.FORWARD_PARSER_PROP, value);
        }
    }

    @Test
    void defaultIsLegacyLineParser() {
        setProp(null);
        GroovyWalker p = GroovyToYamlConverter.selectForwardParser();
        assertNotNull(p);
        assertEquals(LineIndentGroovyWalker.class, p.getClass());
    }

    @Test
    void explicitLegacySelectsLineParser() {
        setProp("legacy");
        assertEquals(LineIndentGroovyWalker.class, GroovyToYamlConverter.selectForwardParser().getClass());
    }

    @Test
    void astFlagSelectsAstParser() {
        setProp("ast");
        assertEquals(AstGroovyWalker.class, GroovyToYamlConverter.selectForwardParser().getClass());
    }

    @Test
    void astParserHandlesMinimalPipeline() {
        // C2: ast walker is now real. Asserts it produces well-formed YAML
        // (downstream visitors consume the same Block IR shape).
        setProp("ast");
        String groovy = "pipeline {\n  agent any\n  stages {\n    stage('A') {\n      steps { echo 'x' }\n    }\n  }\n}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml.startsWith("schemaVersion:"), "Should emit schemaVersion line; got: " + yaml);
        assertTrue(yaml.contains("pipeline:"), "Should emit pipeline: key");
        assertTrue(yaml.contains("stage: A") || yaml.contains("stage: 'A'"),
                "Should emit the stage; got: " + yaml);
    }

    @Test
    void unknownValueRejected() {
        setProp("xyz");
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, GroovyToYamlConverter::selectForwardParser);
        assertTrue(ex.getMessage().contains("xyz"));
    }

    @Test
    void defaultPathStillProducesPipelineYaml() {
        setProp(null);
        String groovy = "pipeline {\n  agent any\n  stages {\n    stage('A') {\n      steps { echo 'x' }\n    }\n  }\n}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml.startsWith("schemaVersion:"), "Should still emit schemaVersion line");
        assertTrue(yaml.contains("pipeline:"), "Should still emit pipeline: key");
    }
}
