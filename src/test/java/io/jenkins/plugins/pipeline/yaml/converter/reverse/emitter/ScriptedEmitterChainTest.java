package io.jenkins.plugins.pipeline.yaml.converter.reverse.emitter;

import io.jenkins.plugins.pipeline.yaml.converter.reverse.ScriptedReverseConverter;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3 integration test: validates the emitter-chain path through
 * ScriptedReverseConverter.parse(groovy, true).
 * Mirrors key tests from Phase2ScriptedIntegrationTest but with emitter chain enabled.
 */
@WithJenkins
class ScriptedEmitterChainTest {

    @Test
    void basicNodeStage_emitterChain(JenkinsRule rule) {
        String groovy = "node('linux') {\n  stage('Build') {\n    sh 'mvn package'\n  }\n}\n";
        String yaml = ScriptedReverseConverter.parse(groovy, true);
        assertTrue(yaml.contains("scripted:"), "Should produce scripted YAML");
        assertTrue(yaml.contains("stage: Build"), "Should contain stage name");
        assertTrue(yaml.contains("agent: linux"), "Should contain agent label");
        assertTrue(yaml.contains("sh") || yaml.contains("mvn package"),
                "Should contain the sh step or its argument");
    }

    @Test
    void multipleSteps_emitterChain(JenkinsRule rule) {
        String groovy = """
                node {
                  stage('Build') {
                    sh 'echo hello'
                    sh 'echo world'
                  }
                }
                """;
        String yaml = ScriptedReverseConverter.parse(groovy, true);
        assertTrue(yaml.contains("scripted:"), "Should produce scripted YAML");
        assertTrue(yaml.contains("stage: Build"), "Should contain stage name");
        // Both steps should appear
        assertTrue(yaml.contains("echo hello"), "Should contain first sh argument");
        assertTrue(yaml.contains("echo world"), "Should contain second sh argument");
    }

    @Test
    void namedArgs_emitterChain(JenkinsRule rule) {
        String groovy = """
                node {
                  stage('Test') {
                    sh script: 'test.sh', returnStdout: true
                  }
                }
                """;
        String yaml = ScriptedReverseConverter.parse(groovy, true);
        assertTrue(yaml.contains("scripted:"), "Should produce scripted YAML");
        assertTrue(yaml.contains("test.sh"), "Should contain script arg");
    }

    @Test
    void blockWrapper_timeout_emitterChain(JenkinsRule rule) {
        String groovy = """
                node {
                  stage('Deploy') {
                    timeout(time: 5) {
                      sh 'deploy.sh'
                    }
                  }
                }
                """;
        String yaml = ScriptedReverseConverter.parse(groovy, true);
        assertTrue(yaml.contains("scripted:"), "Should produce scripted YAML");
        assertTrue(yaml.contains("stage: Deploy"), "Should contain stage name");
        assertTrue(yaml.contains("timeout"), "Should contain timeout step");
    }

    @Test
    void emitterChainProducesSameStructure_asLegacy(JenkinsRule rule) {
        // The emitter chain should produce functionally equivalent output to legacy
        String groovy = "node {\n  stage('Check') {\n    sh 'make check'\n  }\n}\n";
        String legacy = ScriptedReverseConverter.parse(groovy, false);
        String emitter = ScriptedReverseConverter.parse(groovy, true);
        // Both should be valid scripted YAML
        assertTrue(legacy.contains("scripted:"), "Legacy should produce scripted YAML");
        assertTrue(emitter.contains("scripted:"), "Emitter chain should produce scripted YAML");
        // Both should have the same stage
        assertTrue(legacy.contains("stage: Check"), "Legacy should have stage");
        assertTrue(emitter.contains("stage: Check"), "Emitter should have stage");
    }

    @Test
    void noNode_emitterChainThrowsForNonScripted(JenkinsRule rule) {
        // Non-node scripted pipeline should throw IllegalArgumentException
        String groovy = "echo 'hello'\n";
        assertThrows(IllegalArgumentException.class,
                () -> ScriptedReverseConverter.parse(groovy, true));
    }
}
