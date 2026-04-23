package io.jenkins.plugins.pipeline_as_yaml_ng;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.Pipeline;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.Stage;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.agent.Agent;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.YamlValidator;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real-world YAML Jenkinsfile integration tests.
 *
 * Each test loads a full YAML pipeline fixture from {@code src/test/resources/pipelines/},
 * parses it, validates it, generates Groovy, and verifies the output structure.
 * These test realistic production-style pipelines, not synthetic single-feature snippets.
 */
class RealWorldPipelineTest {

    private final YamlParser parser = new YamlParser();
    private final GroovyGenerator generator = new GroovyGenerator();

    // -----------------------------------------------------------------------
    // java-maven-k8s.yaml
    // -----------------------------------------------------------------------

    @Test
    void javaMavenK8s_parsesSuccessfully() throws Exception {
        PipelineRoot root = parse("java-maven-k8s.yaml");
        assertNotNull(root.getPipeline());
        assertEquals(1, root.getSchemaVersion());
    }

    @Test
    void javaMavenK8s_agentIsKubernetes() throws Exception {
        Pipeline p = parse("java-maven-k8s.yaml").getPipeline();
        assertEquals(Agent.Type.KUBERNETES, p.getAgent().getType());
        assertEquals("maven", p.getAgent().getKubernetes().getDefaultContainer());
        assertEquals("kube-agent", p.getAgent().getKubernetes().getInheritFrom());
    }

    @Test
    void javaMavenK8s_hasThreeParameters() throws Exception {
        Pipeline p = parse("java-maven-k8s.yaml").getPipeline();
        assertEquals(3, p.getParameters().size());
        assertEquals("VERSION", p.getParameters().get(0).getName());
        assertEquals("SKIP_TESTS", p.getParameters().get(1).getName());
        assertEquals("DEPLOY_ENV", p.getParameters().get(2).getName());
    }

    @Test
    void javaMavenK8s_hasSixStages() throws Exception {
        Pipeline p = parse("java-maven-k8s.yaml").getPipeline();
        assertEquals(6, p.getStages().size());
        assertEquals("Checkout", p.getStages().get(0).getName());
        assertEquals("Build", p.getStages().get(1).getName());
        assertEquals("Test", p.getStages().get(2).getName());
        assertEquals("Security Scan", p.getStages().get(3).getName());
        assertEquals("Docker Build", p.getStages().get(4).getName());
        assertEquals("Deploy", p.getStages().get(5).getName());
    }

    @Test
    void javaMavenK8s_testStageHasParallelSubstages() throws Exception {
        Stage testStage = parse("java-maven-k8s.yaml").getPipeline().getStages().get(2);
        assertEquals("Test", testStage.getName());
        assertNotNull(testStage.getParallel());
        assertEquals(2, testStage.getParallel().size());
        assertEquals("Unit Tests", testStage.getParallel().get(0).getName());
        assertEquals("Integration Tests", testStage.getParallel().get(1).getName());
    }

    @Test
    void javaMavenK8s_deployHasWhenAndInput() throws Exception {
        Stage deploy = parse("java-maven-k8s.yaml").getPipeline().getStages().get(5);
        assertEquals("Deploy", deploy.getName());
        assertNotNull(deploy.getWhen());
        assertNotNull(deploy.getInput());
        assertEquals("Deploy to ${params.DEPLOY_ENV}?", deploy.getInput().getMessage());
        assertEquals("admin,release-team", deploy.getInput().getSubmitter());
    }

    @Test
    void javaMavenK8s_hasPostConditions() throws Exception {
        Pipeline p = parse("java-maven-k8s.yaml").getPipeline();
        assertNotNull(p.getPost());
        assertNotNull(p.getPost().getAlways());
        assertNotNull(p.getPost().getSuccess());
        assertNotNull(p.getPost().getFailure());
    }

    @Test
    void javaMavenK8s_generatesValidGroovy() throws Exception {
        String groovy = generate("java-maven-k8s.yaml");
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("kubernetes"));
        assertTrue(groovy.contains("defaultContainer 'maven'"));
        assertTrue(groovy.contains("parameters {"));
        assertTrue(groovy.contains("string(name: 'VERSION'"));
        assertTrue(groovy.contains("booleanParam(name: 'SKIP_TESTS'"));
        assertTrue(groovy.contains("choice(name: 'DEPLOY_ENV'"));
        assertTrue(groovy.contains("stages {"));
        assertTrue(groovy.contains("stage('Checkout')"));
        assertTrue(groovy.contains("stage('Build')"));
        assertTrue(groovy.contains("stage('Test')"));
        assertTrue(groovy.contains("parallel {"));
        assertTrue(groovy.contains("stage('Unit Tests')"));
        assertTrue(groovy.contains("stage('Integration Tests')"));
        assertTrue(groovy.contains("withCredentials("));
        assertTrue(groovy.contains("input {"));
        assertTrue(groovy.contains("post {"));
        assertTrue(groovy.contains("cleanWs()"));
    }

    @Test
    void javaMavenK8s_hasNoValidationErrors() throws Exception {
        String yaml = loadYaml("java-maven-k8s.yaml");
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        List<ValidationIssue> errors = issues.stream()
                .filter(i -> i.getSeverity() == ValidationIssue.Severity.ERROR)
                .toList();
        assertTrue(errors.isEmpty(), "Expected no validation errors but got: " + errors);
    }

    @Test
    void javaMavenK8s_groovyIsDeterministic() throws Exception {
        String g1 = generate("java-maven-k8s.yaml");
        String g2 = generate("java-maven-k8s.yaml");
        assertEquals(g1, g2, "Two generations from the same YAML must be identical");
    }

    // -----------------------------------------------------------------------
    // microservices-parallel.yaml
    // -----------------------------------------------------------------------

    @Test
    void microservicesParallel_parsesSuccessfully() throws Exception {
        PipelineRoot root = parse("microservices-parallel.yaml");
        assertNotNull(root.getPipeline());
    }

    @Test
    void microservicesParallel_agentIsDocker() throws Exception {
        Pipeline p = parse("microservices-parallel.yaml").getPipeline();
        assertEquals(Agent.Type.DOCKER, p.getAgent().getType());
        assertEquals("node:18", p.getAgent().getDocker().getImage());
    }

    @Test
    void microservicesParallel_hasMatrix() throws Exception {
        Pipeline p = parse("microservices-parallel.yaml").getPipeline();
        Stage matrixStage = p.getStages().stream()
                .filter(s -> "Cross-Platform Matrix".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(matrixStage.getMatrix());
        assertEquals(2, matrixStage.getMatrix().getAxes().size());
        assertNotNull(matrixStage.getMatrix().getExcludes());
    }

    @Test
    void microservicesParallel_buildServicesHasParallelWithWhen() throws Exception {
        Pipeline p = parse("microservices-parallel.yaml").getPipeline();
        Stage buildStage = p.getStages().stream()
                .filter(s -> "Build Services".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(buildStage.getParallel());
        assertEquals(3, buildStage.getParallel().size());
        // All three have when conditions
        for (Stage sub : buildStage.getParallel()) {
            assertNotNull(sub.getWhen(), "Stage '" + sub.getName() + "' should have a when condition");
        }
    }

    @Test
    void microservicesParallel_generatesValidGroovy() throws Exception {
        String groovy = generate("microservices-parallel.yaml");
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("docker"));
        assertTrue(groovy.contains("node:18"));
        assertTrue(groovy.contains("parallel {"));
        assertTrue(groovy.contains("matrix {"));
        assertTrue(groovy.contains("axes {"));
        assertTrue(groovy.contains("excludes {"));
        assertTrue(groovy.contains("post {"));
    }

    @Test
    void microservicesParallel_hasNoValidationErrors() throws Exception {
        String yaml = loadYaml("microservices-parallel.yaml");
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        List<ValidationIssue> errors = issues.stream()
                .filter(i -> i.getSeverity() == ValidationIssue.Severity.ERROR)
                .toList();
        assertTrue(errors.isEmpty(), "Expected no validation errors but got: " + errors);
    }

    // -----------------------------------------------------------------------
    // properties-preamble-shared-lib.yaml
    // -----------------------------------------------------------------------

    @Test
    void propertiesPreamble_parsesSuccessfully() throws Exception {
        PipelineRoot root = parse("properties-preamble-shared-lib.yaml");
        assertNotNull(root.getPipeline());
        assertNotNull(root.getPropertiesPreamble());
        assertFalse(root.getPropertiesPreamble().isEmpty());
    }

    @Test
    void propertiesPreamble_hasVarsAndCommands() throws Exception {
        PipelineRoot root = parse("properties-preamble-shared-lib.yaml");
        assertNotNull(root.getVars());
        assertEquals("maven", root.getVars().get("BUILD_TOOL"));
        assertNotNull(root.getCommands());
        assertFalse(root.getCommands().isEmpty());
    }

    @Test
    void propertiesPreamble_hasLibrariesAndHelpers() throws Exception {
        Pipeline p = parse("properties-preamble-shared-lib.yaml").getPipeline();
        assertNotNull(p.getLibraries());
        assertEquals(2, p.getLibraries().size());
        assertNotNull(p.getHelpers());
        assertEquals(2, p.getHelpers().size());
    }

    @Test
    void propertiesPreamble_generatesPropertiesBeforePipeline() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        int propsIndex = groovy.indexOf("properties([");
        int pipelineIndex = groovy.indexOf("pipeline {");
        assertTrue(propsIndex >= 0, "Should contain properties([...");
        assertTrue(pipelineIndex >= 0, "Should contain pipeline {");
        assertTrue(propsIndex < pipelineIndex, "properties([...]) must appear before pipeline {}");
    }

    @Test
    void propertiesPreamble_generatesLibraryAnnotation() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("@Library("), "Should contain @Library annotation");
        assertTrue(groovy.contains("jenkins-shared-library@master"));
        assertTrue(groovy.contains("platform-library@main"));
    }

    @Test
    void propertiesPreamble_generatesHelperMethods() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("@NonCPS"), "Should have @NonCPS annotation");
        assertTrue(groovy.contains("def parseConfig("));
        assertTrue(groovy.contains("def isDeployBranch("));
    }

    @Test
    void propertiesPreamble_generatesVars() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("def BUILD_TOOL = 'maven'"));
        assertTrue(groovy.contains("def DEPLOY_REGIONS = "));
    }

    @Test
    void propertiesPreamble_generatesCommands() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("def notifyTeam = {"), "Should generate command closure");
    }

    @Test
    void propertiesPreamble_generatesScriptEntries() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("parametersProvider.branches('master')"));
        assertTrue(groovy.contains("parametersProvider.dropdown("));
    }

    @Test
    void propertiesPreamble_hasSonarAndQualityGate() throws Exception {
        String groovy = generate("properties-preamble-shared-lib.yaml");
        assertTrue(groovy.contains("withSonarQubeEnv("));
        assertTrue(groovy.contains("waitForQualityGate("));
    }

    // -----------------------------------------------------------------------
    // docker-build-deploy.yaml
    // -----------------------------------------------------------------------

    @Test
    void dockerBuildDeploy_parsesSuccessfully() throws Exception {
        PipelineRoot root = parse("docker-build-deploy.yaml");
        assertNotNull(root.getPipeline());
    }

    @Test
    void dockerBuildDeploy_agentIsDockerfile() throws Exception {
        Pipeline p = parse("docker-build-deploy.yaml").getPipeline();
        assertEquals(Agent.Type.DOCKERFILE, p.getAgent().getType());
        assertEquals("Dockerfile.ci", p.getAgent().getDockerfile().getFilename());
        assertEquals("docker/", p.getAgent().getDockerfile().getDir());
    }

    @Test
    void dockerBuildDeploy_hasFourParameterTypes() throws Exception {
        Pipeline p = parse("docker-build-deploy.yaml").getPipeline();
        assertEquals(4, p.getParameters().size());
        // string, booleanParam, text, password
        var kinds = p.getParameters().stream()
                .map(pd -> pd.getKind().name())
                .toList();
        assertTrue(kinds.contains("STRING"));
        assertTrue(kinds.contains("BOOLEAN_PARAM"));
        assertTrue(kinds.contains("TEXT"));
        assertTrue(kinds.contains("PASSWORD"));
    }

    @Test
    void dockerBuildDeploy_hasInputOnDeploy() throws Exception {
        Pipeline p = parse("docker-build-deploy.yaml").getPipeline();
        Stage deploy = p.getStages().stream()
                .filter(s -> "Deploy".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(deploy.getInput());
        assertEquals("Deploy to production?", deploy.getInput().getMessage());
        assertEquals("Yes, deploy", deploy.getInput().getOk());
        assertEquals("admin,devops", deploy.getInput().getSubmitter());
    }

    @Test
    void dockerBuildDeploy_generatesValidGroovy() throws Exception {
        String groovy = generate("docker-build-deploy.yaml");
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("dockerfile"));
        assertTrue(groovy.contains("Dockerfile.ci"));
        assertTrue(groovy.contains("password(name: 'DEPLOY_TOKEN'"));
        assertTrue(groovy.contains("text(name: 'DEPLOY_CONFIG'"));
        assertTrue(groovy.contains("cron("));
        assertTrue(groovy.contains("ansiColor("));
        assertTrue(groovy.contains("buildName "));
        assertTrue(groovy.contains("buildDescription "));
        assertTrue(groovy.contains("dir("));
        assertTrue(groovy.contains("warnError("));
        assertTrue(groovy.contains("withDockerRegistry("));
        assertTrue(groovy.contains("input {"));
    }

    @Test
    void dockerBuildDeploy_hasCaptureAs() throws Exception {
        String groovy = generate("docker-build-deploy.yaml");
        assertTrue(groovy.contains("def COMMIT_MSG = "), "sh with as: should generate variable capture");
        assertTrue(groovy.contains("def IMAGE_SIZE = "), "sh with as: should generate variable capture");
    }

    // -----------------------------------------------------------------------
    // java-multi-jdk.yaml
    // -----------------------------------------------------------------------

    @Test
    void javaMultiJdk_parsesSuccessfully() throws Exception {
        PipelineRoot root = parse("java-multi-jdk.yaml");
        assertNotNull(root.getPipeline());
    }

    @Test
    void javaMultiJdk_agentIsNode() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        assertEquals(Agent.Type.NODE, p.getAgent().getType());
        assertEquals("linux", p.getAgent().getNode().getLabel());
        assertEquals("/opt/builds/activemq", p.getAgent().getNode().getCustomWorkspace());
    }

    @Test
    void javaMultiJdk_hasToolsDirective() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        assertNotNull(p.getTools());
        assertEquals(2, p.getTools().size());
    }

    @Test
    void javaMultiJdk_hasTriggers() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        assertNotNull(p.getTriggers());
        assertEquals(1, p.getTriggers().size());
    }

    @Test
    void javaMultiJdk_sonarStageHasWhen() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        Stage sonar = p.getStages().stream()
                .filter(s -> "SonarQube".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(sonar.getWhen());
    }

    @Test
    void javaMultiJdk_deploySnapshotHasCompoundWhen() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        Stage deploy = p.getStages().stream()
                .filter(s -> "Deploy Snapshot".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(deploy.getWhen());
        assertNotNull(deploy.getWhen().getAllOf(), "Deploy Snapshot should have allOf when condition");
    }

    @Test
    void javaMultiJdk_generatesValidGroovy() throws Exception {
        String groovy = generate("java-multi-jdk.yaml");
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("node"));
        assertTrue(groovy.contains("customWorkspace"));
        assertTrue(groovy.contains("tools {"));
        assertTrue(groovy.contains("cron("));
        assertTrue(groovy.contains("withEnv("));
        assertTrue(groovy.contains("retry("));
        assertTrue(groovy.contains("withSonarQubeEnv("));
        assertTrue(groovy.contains("waitForQualityGate("));
        assertTrue(groovy.contains("post {"));
        assertTrue(groovy.contains("deleteDir()"));
    }

    @Test
    void javaMultiJdk_hasAllFivePostConditions() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        assertNotNull(p.getPost().getAlways());
        assertNotNull(p.getPost().getSuccess());
        assertNotNull(p.getPost().getFailure());
        assertNotNull(p.getPost().getUnstable());
        assertNotNull(p.getPost().getCleanup());
    }

    @Test
    void javaMultiJdk_releaseStageHasTagWhen() throws Exception {
        Pipeline p = parse("java-multi-jdk.yaml").getPipeline();
        Stage release = p.getStages().stream()
                .filter(s -> "Release".equals(s.getName()))
                .findFirst().orElseThrow();
        assertNotNull(release.getWhen());
        assertNotNull(release.getWhen().getTag(), "Release stage should have tag when");
    }

    // -----------------------------------------------------------------------
    // full-declarative.yaml (existing fixture)
    // -----------------------------------------------------------------------

    @Test
    void fullDeclarative_generatesValidGroovy() throws Exception {
        String groovy = generate("full-declarative.yaml");
        assertTrue(groovy.contains("pipeline {"));
        assertTrue(groovy.contains("agent { label"));
        assertTrue(groovy.contains("environment {"));
        assertTrue(groovy.contains("parameters {"));
        assertTrue(groovy.contains("stage('Build')"));
        assertTrue(groovy.contains("stage('Test')"));
        assertTrue(groovy.contains("stage('Deploy')"));
        assertTrue(groovy.contains("withCredentials("));
        assertTrue(groovy.contains("post {"));
        assertTrue(groovy.contains("always {"));
    }

    @Test
    void fullDeclarative_hasNoValidationErrors() throws Exception {
        String yaml = loadYaml("full-declarative.yaml");
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        List<ValidationIssue> errors = issues.stream()
                .filter(i -> i.getSeverity() == ValidationIssue.Severity.ERROR)
                .toList();
        assertTrue(errors.isEmpty(), "Expected no validation errors but got: " + errors);
    }

    // -----------------------------------------------------------------------
    // Cross-cutting: all fixtures are deterministic
    // -----------------------------------------------------------------------

    @Test
    void allFixtures_produceDeterministicOutput() throws Exception {
        String[] fixtures = {
            "minimal.yaml",
            "full-declarative.yaml",
            "java-maven-k8s.yaml",
            "microservices-parallel.yaml",
            "properties-preamble-shared-lib.yaml",
            "docker-build-deploy.yaml",
            "java-multi-jdk.yaml"
        };
        for (String fixture : fixtures) {
            String g1 = generate(fixture);
            String g2 = generate(fixture);
            assertEquals(g1, g2, "Non-deterministic output for " + fixture);
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private PipelineRoot parse(String filename) throws Exception {
        return parser.parse(loadYaml(filename));
    }

    private String generate(String filename) throws Exception {
        return generator.generate(parse(filename));
    }

    private String loadYaml(String filename) throws IOException {
        String path = "/pipelines/" + filename;
        try (InputStream is = getClass().getResourceAsStream(path)) {
            assertNotNull(is, "Test resource not found: " + path);
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
