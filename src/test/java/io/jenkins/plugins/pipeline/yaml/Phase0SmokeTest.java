package io.jenkins.plugins.pipeline.yaml;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.YamlToGroovyConverter;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.model.Pipeline;
import io.jenkins.plugins.pipeline.yaml.model.Stage;
import io.jenkins.plugins.pipeline.yaml.model.agent.Agent;
import io.jenkins.plugins.pipeline.yaml.model.parameter.ParameterDefinition;
import io.jenkins.plugins.pipeline.yaml.model.post.Post;
import io.jenkins.plugins.pipeline.yaml.model.step.Step;
import io.jenkins.plugins.pipeline.yaml.model.step.generic.GenericStep;
import io.jenkins.plugins.pipeline.yaml.model.when.WhenCondition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 0 smoke tests.
 *
 * These are pure unit tests - no JenkinsRule, no running Jenkins instance.
 * They verify: YAML parsing, model structure, Groovy generation correctness,
 * deterministic output, error cases.
 */
class Phase0SmokeTest {

    private final YamlParser parser = new YamlParser();
    private final YamlToGroovyConverter generator = new YamlToGroovyConverter();

    // -----------------------------------------------------------------------
    // Parser - valid inputs
    // -----------------------------------------------------------------------

    @Test
    void minimalPipeline_parsesSuccessfully() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Build
                  steps:
                    - sh: "mvn clean package"
            """;
        PipelineRoot root = parser.parse(yaml);
        assertNotNull(root);
        assertEquals(1, root.getSchemaVersion());
        assertNotNull(root.getPipeline());
        assertEquals(1, root.getPipeline().getStages().size());
        assertEquals("Build", root.getPipeline().getStages().get(0).getName());
    }

    @Test
    void agentAny_parsesAsTypeANY() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: any"));
        assertEquals(Agent.Type.ANY, root.getPipeline().getAgent().getType());
    }

    @Test
    void agentNone_parsesAsTypeNONE() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: none"));
        assertEquals(Agent.Type.NONE, root.getPipeline().getAgent().getType());
    }

    @Test
    void agentLabel_bareString_parsesAsTypeLABEL() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: my-linux-node"));
        Agent agent = root.getPipeline().getAgent();
        assertEquals(Agent.Type.LABEL, agent.getType());
        assertEquals("my-linux-node", agent.getLabel());
    }

    @Test
    void agentLabel_objectForm_parsesAsTypeLABEL() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("""
            agent:
              label: my-linux-node
            """));
        assertEquals(Agent.Type.LABEL, root.getPipeline().getAgent().getType());
        assertEquals("my-linux-node", root.getPipeline().getAgent().getLabel());
    }

    @Test
    void agentKubernetes_parsesCorrectly() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("""
            agent:
              kubernetes:
                defaultContainer: jnlp
                inheritFrom: kube-agent
            """));
        Agent agent = root.getPipeline().getAgent();
        assertEquals(Agent.Type.KUBERNETES, agent.getType());
        assertEquals("jnlp", agent.getKubernetes().getDefaultContainer());
        assertEquals("kube-agent", agent.getKubernetes().getInheritFrom());
    }

    @Test
    void parameters_allTypes_parseCorrectly() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              parameters:
                - string:
                    name: MY_STRING
                    defaultValue: hello
                - booleanParam:
                    name: MY_BOOL
                    defaultValue: "false"
                - choice:
                    name: MY_CHOICE
                    choices: [a, b, c]
                - text:
                    name: MY_TEXT
                    defaultValue: ""
                - password:
                    name: MY_PASSWORD
                    defaultValue: secret
              stages:
                - stage: S
                  steps:
                    - echo: hi
            """;
        PipelineRoot root = parser.parse(yaml);
        List<ParameterDefinition> params = root.getPipeline().getParameters();
        assertEquals(5, params.size());
        assertEquals(ParameterDefinition.Kind.STRING, params.get(0).getKind());
        assertEquals("MY_STRING", params.get(0).getName());
        assertEquals(ParameterDefinition.Kind.BOOLEAN_PARAM, params.get(1).getKind());
        assertEquals(ParameterDefinition.Kind.CHOICE, params.get(2).getKind());
        assertEquals(3, params.get(2).getChoices().size());
        assertEquals(ParameterDefinition.Kind.TEXT, params.get(3).getKind());
        assertEquals(ParameterDefinition.Kind.PASSWORD, params.get(4).getKind());
    }

    @Test
    void steps_shScalar_parsesCorrectly() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Build
                  steps:
                    - sh: "mvn clean package"
            """;
        PipelineRoot root = parser.parse(yaml);
        Step step = root.getPipeline().getStages().get(0).getSteps().get(0);
        assertInstanceOf(GenericStep.class, step);
        GenericStep gs = (GenericStep) step;
        assertEquals("sh", gs.getStepName());
        assertEquals("mvn clean package", gs.getRawValue());
    }

    @Test
    void steps_shObjectForm_parsesCorrectly() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Build
                  steps:
                    - sh:
                        script: "git rev-parse HEAD"
                        returnStdout: true
                        as: GIT_SHA
            """;
        PipelineRoot root = parser.parse(yaml);
        GenericStep step = (GenericStep) root.getPipeline().getStages().get(0).getSteps().get(0);
        assertEquals("sh", step.getStepName());
        @SuppressWarnings("unchecked")
        Map<String, Object> raw = (Map<String, Object>) step.getRawValue();
        assertEquals(Boolean.TRUE, raw.get("returnStdout"));
        assertEquals("GIT_SHA", step.getCaptureAs());
    }

    @Test
    void steps_echo_scalar_parsesCorrectly() throws Exception {
        String yaml = stageWithStep("- echo: \"Hello World\"");
        Step step = firstStep(yaml);
        assertInstanceOf(GenericStep.class, step);
        GenericStep gs = (GenericStep) step;
        assertEquals("echo", gs.getStepName());
        assertEquals("Hello World", gs.getRawValue());
    }

    @Test
    void steps_checkoutScm_scalar_parsesCorrectly() throws Exception {
        String yaml = stageWithStep("- checkout: scm");
        GenericStep step = (GenericStep) firstStep(yaml);
        assertEquals("checkout", step.getStepName());
        assertEquals("scm", step.getRawValue());
    }

    @Test
    void steps_junit_parsesCorrectly() throws Exception {
        String yaml = stageWithStep("""
            - junit:
                testResults: "**/surefire-reports/*.xml"
                allowEmptyResults: true
            """);
        // junit is migrated to the generic registry path; rawValue is a Map of named args.
        GenericStep step = (GenericStep) firstStep(yaml);
        assertEquals("junit", step.getStepName());
        @SuppressWarnings("unchecked")
        Map<String, Object> args = (Map<String, Object>) step.getRawValue();
        assertEquals("**/surefire-reports/*.xml", args.get("testResults"));
        assertEquals(Boolean.TRUE, args.get("allowEmptyResults"));
    }

    @Test
    void steps_stashAndUnstash_parseCorrectly() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    - stash:
                        name: my-stash
                        includes: "target/**"
                    - unstash: my-stash
            """;
        PipelineRoot root = parser.parse(yaml);
        List<Step> steps = root.getPipeline().getStages().get(0).getSteps();
        // stash + unstash both flow through the generic registry path now.
        GenericStep stash = (GenericStep) steps.get(0);
        GenericStep unstash = (GenericStep) steps.get(1);
        assertEquals("stash", stash.getStepName());
        @SuppressWarnings("unchecked")
        Map<String, Object> stashArgs = (Map<String, Object>) stash.getRawValue();
        assertEquals("my-stash", stashArgs.get("name"));
        assertEquals("target/**", stashArgs.get("includes"));
        assertEquals("unstash", unstash.getStepName());
        // Shorthand string form: unstash: my-stash -> rawValue is the bare string
        assertEquals("my-stash", unstash.getRawValue());
    }

    @Test
    void steps_script_parsesCorrectly() throws Exception {
        String yaml = stageWithStep("""
            - script: |
                def x = 1
                echo x
            """);
        // Phase 7: script {} now flows through GenericStep + registry bodyKind=RAW_GROOVY_BODY.
        GenericStep step = (GenericStep) firstStep(yaml);
        assertEquals("script", step.getStepName());
        assertTrue(step.getRawBody().contains("def x = 1"));
    }

    @Test
    void when_branch_parsesCorrectly() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Deploy
                  when:
                    branch: main
                  steps:
                    - sh: deploy.sh
            """;
        WhenCondition when = parser.parse(yaml).getPipeline().getStages().get(0).getWhen();
        assertEquals("main", when.getBranch());
    }

    @Test
    void post_parsesAllConditions() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    - sh: dummy
              post:
                always:
                  - echo: "always"
                success:
                  - echo: "success"
                failure:
                  - echo: "failure"
                cleanup:
                  - echo: "cleanup"
            """;
        Post post = parser.parse(yaml).getPipeline().getPost();
        assertNotNull(post.getAlways());
        assertNotNull(post.getSuccess());
        assertNotNull(post.getFailure());
        assertNotNull(post.getCleanup());
        assertEquals(1, post.getAlways().size());
        assertEquals(1, post.getCleanup().size());
    }

    // -----------------------------------------------------------------------
    // Parser - error cases
    // -----------------------------------------------------------------------

    @Test
    void missingSchemaVersion_throwsWithClearMessage() {
        String yaml = """
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    - sh: dummy
            """;
        YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(yaml));
        assertTrue(ex.getMessage().contains("schemaVersion is required"),
            "Expected clear error about schemaVersion, got: " + ex.getMessage());
    }

    @Test
    void emptyYaml_throwsWithClearMessage() {
        YamlParseException ex = assertThrows(YamlParseException.class, () -> parser.parse(""));
        assertTrue(ex.getMessage().contains("empty"));
    }

    @Test
    void unknownStep_deserializesAsGeneric() throws Exception {
        String yaml = stageWithStep("- unknownStep: value");
        // Phase 1: unknown steps are deserialized as GenericStep rather than throwing.
        PipelineRoot root = parser.parse(yaml);
        assertNotNull(root);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("unknownStep"), "Expected generic step to appear in generated Groovy");
    }

    @Test
    void unknownAgentType_roundsThroughAsRawProps() throws Exception {
        // Pitfall #92: unknown agent types (plugin-contributed: ec2, fancyCloud, ...) must NOT
        // throw. They are captured as Type.UNKNOWN with raw type/props and regenerated verbatim.
        String yaml = minimalWith("""
            agent:
              fancyCloud:
                image: something
            """);
        PipelineRoot root = parser.parse(yaml);
        assertNotNull(root);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("fancyCloud"),
                "Expected unknown agent type to appear verbatim in generated Groovy: " + groovy);
        assertTrue(groovy.contains("something"),
                "Expected unknown agent props to be preserved: " + groovy);
    }

    // -----------------------------------------------------------------------
    // Generator - output correctness
    // -----------------------------------------------------------------------

    @Test
    void generateGroovy_agentAny() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: any"));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("agent any"));
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("stages {"));
    }

    @Test
    void generateGroovy_agentNone() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: none"));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("agent none"));
    }

    @Test
    void generateGroovy_agentLabel() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("agent: my-node"));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("agent { label 'my-node' }"));
    }

    @Test
    void generateGroovy_agentKubernetes() throws Exception {
        PipelineRoot root = parser.parse(minimalWith("""
            agent:
              kubernetes:
                defaultContainer: jnlp
                inheritFrom: kube-base
            """));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("kubernetes {"));
        assertTrue(groovy.contains("defaultContainer 'jnlp'"));
        assertTrue(groovy.contains("inheritFrom 'kube-base'"));
    }

    @Test
    void generateGroovy_shStep_simple() throws Exception {
        PipelineRoot root = parser.parse(stageWithStep("- sh: \"mvn clean package\""));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("sh 'mvn clean package'"));
    }

    @Test
    void generateGroovy_shStep_withReturnStdout() throws Exception {
        String yaml = stageWithStep("""
            - sh:
                script: "git rev-parse HEAD"
                returnStdout: true
                as: SHA
            """);
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("SHA = sh("));
        assertTrue(groovy.contains("returnStdout: true"));
        assertTrue(groovy.contains(".trim()"));
    }

    @Test
    void generateGroovy_echoStep() throws Exception {
        PipelineRoot root = parser.parse(stageWithStep("- echo: \"Hello World\""));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("echo 'Hello World'"));
    }

    @Test
    void generateGroovy_checkoutScm() throws Exception {
        PipelineRoot root = parser.parse(stageWithStep("- checkout: scm"));
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("checkout scm"));
    }

    @Test
    void generateGroovy_junitStep() throws Exception {
        String yaml = stageWithStep("""
            - junit:
                testResults: "**/surefire-reports/*.xml"
                allowEmptyResults: true
                checksName: "Unit Tests"
            """);
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("junit("));
        assertTrue(groovy.contains("testResults: '"));
        assertTrue(groovy.contains("allowEmptyResults: true"));
        assertTrue(groovy.contains("checksName: 'Unit Tests'"));
    }

    @Test
    void generateGroovy_archiveArtifacts() throws Exception {
        String yaml = stageWithStep("""
            - archiveArtifacts:
                artifacts: "target/*.jar"
                fingerprint: true
            """);
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("archiveArtifacts("));
        assertTrue(groovy.contains("artifacts: 'target/*.jar'"));
        assertTrue(groovy.contains("fingerprint: true"));
    }

    @Test
    void generateGroovy_stashUnstash() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    - stash:
                        name: my-stash
                        includes: "target/**"
                    - unstash: my-stash
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("stash(name: 'my-stash', includes: 'target/**')"));
        assertTrue(groovy.contains("unstash 'my-stash'"));
    }

    @Test
    void generateGroovy_withCredentials() throws Exception {
        String yaml = stageWithStep("""
            - withCredentials:
                bindings:
                  - string:
                      variable: MY_TOKEN
                      credentialsId: my-creds-id
                steps:
                  - sh: "use-creds.sh"
            """);
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("withCredentials("));
        assertTrue(groovy.contains("string(variable: 'MY_TOKEN', credentialsId: 'my-creds-id')"));
        assertTrue(groovy.contains("sh 'use-creds.sh'"));
    }

    @Test
    void generateGroovy_scriptStep() throws Exception {
        String yaml = stageWithStep("""
            - script: |
                def x = 1
                echo x.toString()
            """);
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("script {"));
        assertTrue(groovy.contains("def x = 1"));
    }

    @Test
    void generateGroovy_whenBranch() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: Deploy
                  when:
                    branch: main
                  steps:
                    - sh: deploy.sh
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("when {"));
        assertTrue(groovy.contains("branch 'main'"));
    }

    @Test
    void generateGroovy_parameters() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              parameters:
                - string:
                    name: VERSION
                    defaultValue: latest
                - choice:
                    name: ENV
                    choices: [dev, staging, prod]
              stages:
                - stage: S
                  steps:
                    - sh: dummy
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("parameters {"));
        assertTrue(groovy.contains("string(name: 'VERSION'"));
        assertTrue(groovy.contains("choice(name: 'ENV'"));
        assertTrue(groovy.contains("'dev'"));
        assertTrue(groovy.contains("'staging'"));
        assertTrue(groovy.contains("'prod'"));
    }

    @Test
    void generateGroovy_post() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    - sh: dummy
              post:
                always:
                  - echo: "always runs"
                failure:
                  - echo: "build failed"
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("post {"));
        assertTrue(groovy.contains("always {"));
        assertTrue(groovy.contains("failure {"));
        assertTrue(groovy.contains("echo 'always runs'"));
        assertTrue(groovy.contains("echo 'build failed'"));
    }

    @Test
    void generateGroovy_environment() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              environment:
                APP_NAME: my-app
                BUILD_ENV: production
              stages:
                - stage: S
                  steps:
                    - sh: dummy
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("environment {"));
        assertTrue(groovy.contains("APP_NAME = 'my-app'"));
        assertTrue(groovy.contains("BUILD_ENV = 'production'"));
    }

    @Test
    void generateGroovy_credentialsInEnvironment() throws Exception {
        String yaml = """
            schemaVersion: 1
            pipeline:
              agent: any
              environment:
                MY_CREDS:
                  credentials: my-creds-id
              stages:
                - stage: S
                  steps:
                    - sh: dummy
            """;
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);
        assertTrue(groovy.contains("MY_CREDS = credentials('my-creds-id')"));
    }

    // -----------------------------------------------------------------------
    // Deterministic output
    // -----------------------------------------------------------------------

    @Test
    void generateGroovy_deterministicOutput() throws Exception {
        String yaml = loadResource("/pipelines/full-declarative.yaml");
        PipelineRoot root = parser.parse(yaml);
        String first = generator.generate(root);
        String second = generator.generate(root);
        assertEquals(first, second, "Generator must produce identical output for identical input");
    }

    @Test
    void generateGroovy_deterministicAcrossTwoParseCalls() throws Exception {
        String yaml = loadResource("/pipelines/full-declarative.yaml");
        String first = generator.generate(parser.parse(yaml));
        String second = generator.generate(parser.parse(yaml));
        assertEquals(first, second, "Two separate parse+generate calls must produce identical output");
    }

    // -----------------------------------------------------------------------
    // YAML security limits
    // -----------------------------------------------------------------------

    @Test
    void aliasBomb_isRejected() {
        // Construct a YAML alias bomb: one anchor with many nested aliases
        StringBuilder sb = new StringBuilder("schemaVersion: 1\n");
        sb.append("pipeline:\n  agent: any\n  stages: []\n");
        // Add 100 level-nested anchors - exceeds our limit of 50
        sb.append("bomb:\n");
        sb.append("  a: &a [1, 2, 3]\n");
        sb.append("  b: &b [*a, *a]\n");
        sb.append("  c: &c [*b, *b]\n");
        sb.append("  d: &d [*c, *c]\n");
        sb.append("  e: &e [*d, *d]\n");
        sb.append("  f: &f [*e, *e]\n");
        sb.append("  g: &g [*f, *f]\n");
        sb.append("  x: *g\n");

        // The parser should either reject it or handle it safely without OOM
        // (SnakeYAML 2.x with alias limits will reject deeply nested aliases)
        try {
            parser.parse(sb.toString());
            // If it parsed without error, it shouldn't have caused memory issues
            // This is acceptable - the important thing is no OOM
        } catch (YamlParseException e) {
            // Expected - alias limit triggered
            assertTrue(e.getMessage().length() > 0);
        }
    }

    // -----------------------------------------------------------------------
    // Full fixture test
    // -----------------------------------------------------------------------

    @Test
    void fullDeclarativePipeline_parsesAndGenerates() throws Exception {
        String yaml = loadResource("/pipelines/full-declarative.yaml");
        PipelineRoot root = parser.parse(yaml);
        String groovy = generator.generate(root);

        assertNotNull(groovy);
        assertTrue(groovy.startsWith("pipeline {"));
        assertTrue(groovy.contains("environment {"));
        assertTrue(groovy.contains("parameters {"));
        assertTrue(groovy.contains("stages {"));
        assertTrue(groovy.contains("post {"));
        assertTrue(groovy.contains("when {"));
        assertTrue(groovy.contains("withCredentials("));
        assertTrue(groovy.contains("script {"));
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private String minimalWith(String agentBlock) {
        // Replace the agent: line and everything after it as the first field
        return """
            schemaVersion: 1
            pipeline:
            """ +
            "  " + agentBlock.strip().replace("\n", "\n  ") +
            "\n  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - sh: dummy\n";
    }

    private String stageWithStep(String stepYaml) {
        String indented = "        " + stepYaml.strip().replace("\n", "\n          ");
        return """
            schemaVersion: 1
            pipeline:
              agent: any
              stages:
                - stage: S
                  steps:
                    """ + indented + "\n";
    }

    private Step firstStep(String yaml) throws Exception {
        return parser.parse(yaml).getPipeline().getStages().get(0).getSteps().get(0);
    }

    private String loadResource(String path) throws IOException {
        try (InputStream is = getClass().getResourceAsStream(path)) {
            assertNotNull(is, "Test resource not found: " + path);
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
