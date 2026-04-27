package io.jenkins.plugins.pipeline.yaml.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Phase 2 step 2.0 commit C3: scripted top-level {@code node('label') { ... }}
 * detection.
 *
 * <p>These tests exercise the {@link AstGroovyWalker#parseScriptedNodeBlock}
 * IR-construction path directly. C3 is foundation-only - downstream YAML
 * emission for scripted IR lands in step 2.14, so these tests assert
 * structural correctness on the {@link GroovyToYamlConverter.Block} tree, not
 * end-to-end YAML output.
 *
 * <p>Why direct unit tests instead of going through {@link GroovyToYamlConverter#convert}:
 * {@code convert()}'s top-level dispatch still routes scripted-only sources to
 * {@code scriptedFallback(groovy)} (the Phase 1.5.8 sentinel). Wiring the AST
 * scripted path into {@code convert()} requires the 2.14 emit visitors; until
 * then, the scripted AST path is callable but not auto-dispatched.
 */
class AstScriptedNodeDetectionTest {

    private final AstGroovyWalker parser = new AstGroovyWalker();

    @Test
    void detectsBareNodeWithLabel() {
        String groovy = String.join("\n",
                "node('linux') {",
                "  echo 'hello'",
                "  sh 'make build'",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNotNull(block, "parseScriptedNodeBlock should detect a top-level node call");
        assertEquals("node('linux')", block.header);
        assertEquals(2, block.children.size());
        assertEquals("echo 'hello'", block.children.get(0));
        assertEquals("sh 'make build'", block.children.get(1));
    }

    @Test
    void detectsNodeWithoutLabel() {
        String groovy = String.join("\n",
                "node {",
                "  echo 'no label'",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNotNull(block);
        assertEquals("node", block.header);
        assertEquals(1, block.children.size());
        assertEquals("echo 'no label'", block.children.get(0));
    }

    @Test
    void detectsNodeWithStagesInside() {
        String groovy = String.join("\n",
                "node('build') {",
                "  stage('Compile') {",
                "    sh 'mvn compile'",
                "  }",
                "  stage('Test') {",
                "    sh 'mvn test'",
                "  }",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNotNull(block);
        assertEquals("node('build')", block.header);
        assertEquals(2, block.children.size());
        assertTrue(block.children.get(0) instanceof GroovyToYamlConverter.Block,
                "first child should be a nested Block (stage)");
        GroovyToYamlConverter.Block firstStage = (GroovyToYamlConverter.Block) block.children.get(0);
        assertEquals("stage('Compile')", firstStage.header);
        assertEquals(1, firstStage.children.size());
        assertEquals("sh 'mvn compile'", firstStage.children.get(0));
    }

    @Test
    void returnsNullWhenNoTopLevelNode() {
        String groovy = String.join("\n",
                "pipeline {",
                "  agent any",
                "  stages {",
                "    stage('a') {",
                "      steps { echo 'x' }",
                "    }",
                "  }",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNull(block, "pipeline-style source must NOT be detected as a node block");
    }

    @Test
    void returnsNullForBareNodeCallWithoutClosure() {
        // `node('x')` as a function call (no closure body) is NOT a scripted entry.
        // This shape is rare but legal (e.g. inside other blocks); detection must
        // require a trailing closure to avoid false positives.
        String groovy = "node('x')";
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNull(block);
    }

    @Test
    void detectsNodeAfterPreamble() {
        // Top-level scripted Jenkinsfiles often have @Library / def vars / properties()
        // before the node block. Detection must walk all top-level statements, not
        // just the first.
        String groovy = String.join("\n",
                "@Library('shared') _",
                "def buildVersion = '1.0'",
                "properties([disableConcurrentBuilds()])",
                "node('linux') {",
                "  echo \"version=${buildVersion}\"",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNotNull(block);
        assertEquals("node('linux')", block.header);
        assertEquals(1, block.children.size());
    }

    @Test
    void detectsNodeWithNamedArgsHeader() {
        // Groovy named-arg form: node(label: 'x', customWorkspace: '/tmp') { ... }
        // Header reconstruction must capture the full call source verbatim.
        String groovy = String.join("\n",
                "node(label: 'linux', customWorkspace: '/tmp/ws') {",
                "  sh 'ls'",
                "}");
        GroovyToYamlConverter.Block block = parser.parseScriptedNodeBlock(lines(groovy));
        assertNotNull(block);
        assertEquals("node(label: 'linux', customWorkspace: '/tmp/ws')", block.header);
        assertEquals(1, block.children.size());
        assertEquals("sh 'ls'", block.children.get(0));
    }

    @Test
    void compilationFailureThrows() {
        // Unparseable Groovy should bubble up (caller's sanitiseYamlOutput absorbs it).
        // Distinct from "no node found", which returns null.
        String groovy = "node('x') { this is not valid groovy [[[ }";
        try {
            parser.parseScriptedNodeBlock(lines(groovy));
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("compilation failed")
                            || expected.getMessage().toLowerCase().contains("compil"),
                    "expected compilation failure message, got: " + expected.getMessage());
            return;
        }
        // If no exception was thrown, the parser silently accepted invalid input -
        // that's a regression we want to flag.
        org.junit.jupiter.api.Assertions.fail("Expected IllegalStateException on unparseable Groovy");
    }

    private static List<String> lines(String s) {
        return List.of(s.split("\n", -1));
    }
}
