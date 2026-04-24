package io.jenkins.plugins.pipeline_as_yaml_ng;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyToYamlConverter;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tests for GroovyToYamlConverter: verifies round-trip YAML -> Groovy -> YAML.
 */
public class GroovyToYamlConverterTest {

    private final YamlParser parser = new YamlParser();
    private final GroovyGenerator gen = new GroovyGenerator();

    private String groovy(String yaml) throws Exception {
        return gen.generate(parser.parse(yaml));
    }

    /** Convert Groovy back to YAML, then verify the YAML parses and produces Groovy. */
    private void assertRoundTrip(String yaml) throws Exception {
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertNotNull("Converted YAML should not be null", yamlBack);
        assertTrue("Converted YAML must start with schemaVersion", yamlBack.startsWith("schemaVersion: 1"));
        assertTrue("Converted YAML must contain pipeline:", yamlBack.contains("pipeline:"));
        // Parse back to verify it's valid YAML that our parser accepts
        String groovyRoundTrip = groovy(yamlBack);
        assertNotNull("Round-trip Groovy should not be null", groovyRoundTrip);
        assertTrue("Round-trip Groovy must contain pipeline {", groovyRoundTrip.contains("pipeline {"));
    }

    // -- Basic pipelines --

    @Test public void roundTrip_minimal() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n");
    }

    @Test public void roundTrip_agentNone() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: none\n  stages:\n    - stage: S\n      agent: any\n      steps:\n        - echo: hello\n");
    }

    @Test public void roundTrip_agentLabel() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent:\n    label: linux\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("label:"));
        assertTrue(yamlBack, yamlBack.contains("linux"));
    }

    @Test public void roundTrip_agentDocker() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent:\n    docker:\n      image: maven:3.8\n      args: -v /tmp:/tmp\n  stages:\n    - stage: S\n      steps:\n        - sh: mvn test\n");
    }

    @Test public void roundTrip_agentKubernetes() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent:\n    kubernetes:\n      defaultContainer: maven\n      inheritFrom: kube-agent\n  stages:\n    - stage: S\n      steps:\n        - sh: mvn test\n");
    }

    // -- Environment --

    @Test public void roundTrip_environment() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  environment:\n    APP: myapp\n    VERSION: \"1.0\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("environment:"));
        assertTrue(yamlBack, yamlBack.contains("APP:"));
    }

    @Test public void roundTrip_environmentCredentials() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  environment:\n    SECRET:\n      credentials: my-secret\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("credentials:"));
        assertTrue(yamlBack, yamlBack.contains("my-secret"));
    }

    // -- Parameters --

    @Test public void roundTrip_parameters() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  parameters:\n    - string:\n        name: VERSION\n        defaultValue: \"1.0\"\n    - booleanParam:\n        name: SKIP_TESTS\n        defaultValue: false\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("parameters:"));
        assertTrue(yamlBack, yamlBack.contains("string:"));
        assertTrue(yamlBack, yamlBack.contains("VERSION"));
        assertTrue(yamlBack, yamlBack.contains("booleanParam:"));
    }

    @Test public void roundTrip_choiceParam() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  parameters:\n    - choice:\n        name: ENV\n        choices:\n          - dev\n          - staging\n          - prod\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("choice:"));
        assertTrue(yamlBack, yamlBack.contains("dev"));
    }

    // -- Options --

    @Test public void roundTrip_options() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - timeout:\n        time: 30\n        unit: MINUTES\n    - timestamps: true\n    - retry: 3\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("options:"));
        assertTrue(yamlBack, yamlBack.contains("timeout:"));
        assertTrue(yamlBack, yamlBack.contains("timestamps:"));
    }

    // -- Triggers --

    @Test public void roundTrip_triggers() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - cron: H/15 * * * *\n    - pollSCM: H * * * *\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("triggers:"));
        assertTrue(yamlBack, yamlBack.contains("cron:"));
        assertTrue(yamlBack, yamlBack.contains("pollSCM:"));
    }

    // -- Stages --

    @Test public void roundTrip_multiStage() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n    - stage: Test\n      steps:\n        - sh: mvn verify\n    - stage: Deploy\n      steps:\n        - sh: deploy.sh\n");
    }

    @Test public void roundTrip_parallelStages() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Tests\n      parallel:\n        - stage: Unit\n          steps:\n            - sh: mvn test\n        - stage: Integration\n          steps:\n            - sh: mvn verify\n");
    }

    @Test public void roundTrip_nestedStages() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Parent\n      stages:\n        - stage: Child1\n          steps:\n            - sh: echo child1\n        - stage: Child2\n          steps:\n            - sh: echo child2\n");
    }

    // -- Steps --

    @Test public void roundTrip_stepsWithNamedParams() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - archiveArtifacts:\n            artifacts: \"target/*.jar\"\n            allowEmptyArchive: true\n        - junit:\n            testResults: \"**/surefire-reports/*.xml\"\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("archiveArtifacts:"));
        assertTrue(yamlBack, yamlBack.contains("junit:"));
    }

    @Test public void roundTrip_wrapperDir() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - dir:\n            path: build\n            steps:\n              - sh: make\n");
    }

    @Test public void roundTrip_wrapperTimeout() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - timeout:\n            time: 10\n            unit: MINUTES\n            steps:\n              - sh: long-build.sh\n");
    }

    @Test public void roundTrip_scriptBlock() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - script: |\n            def x = 1\n            echo x\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("script:"));
    }

    // -- When conditions --

    @Test public void roundTrip_whenBranch() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      when:\n        branch: main\n      steps:\n        - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("when:"));
        assertTrue(yamlBack, yamlBack.contains("branch:"));
        assertTrue(yamlBack, yamlBack.contains("main"));
    }

    @Test public void roundTrip_whenAllOf() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      when:\n        allOf:\n          - branch: main\n          - expression: params.DEPLOY\n      steps:\n        - sh: deploy.sh\n");
    }

    // -- Post --

    @Test public void roundTrip_post() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sh: build.sh\n  post:\n    always:\n      - echo: done\n    failure:\n      - echo: failed\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("post:"));
        assertTrue(yamlBack, yamlBack.contains("always:"));
        assertTrue(yamlBack, yamlBack.contains("failure:"));
    }

    // -- Checkout with $class --

    @Test public void roundTrip_checkoutClassGitSCM() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Clone\n      steps:\n        - checkout:\n            $class: GitSCM\n            branches:\n              - name: \"*/main\"\n            userRemoteConfigs:\n              - url: https://github.com/org/app.git\n                credentialsId: github-creds\n";
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain checkout(", groovyOut.contains("checkout("));
        assertTrue("Groovy must contain $class", groovyOut.contains("'$class': 'GitSCM'"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("checkout:"));
        assertTrue(yamlBack, yamlBack.contains("$class"));
        assertTrue(yamlBack, yamlBack.contains("GitSCM"));
    }

    // -- Direct conversion tests (known Groovy input) --

    @Test public void direct_simpleAgentAny() {
        String groovy = "pipeline {\n    agent any\n    stages {\n        stage('Build') {\n            steps {\n                sh 'mvn package'\n            }\n        }\n    }\n}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("agent: any"));
        assertTrue(yaml, yaml.contains("- stage: Build"));
        assertTrue(yaml, yaml.contains("- sh: mvn package"));
    }

    @Test public void direct_multipleSteps() {
        String groovy = "pipeline {\n    agent any\n    stages {\n        stage('Test') {\n            steps {\n                echo 'Running tests'\n                sh 'mvn test'\n                junit(testResults: '**/surefire-reports/*.xml', allowEmptyResults: true)\n            }\n        }\n    }\n}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("- echo: Running tests"));
        assertTrue(yaml, yaml.contains("- sh: mvn test"));
        assertTrue(yaml, yaml.contains("- junit:"));
        assertTrue(yaml, yaml.contains("testResults:"));
    }

    @Test public void direct_emptyInput_throws() {
        assertThrows(IllegalArgumentException.class, () -> GroovyToYamlConverter.convert(""));
        assertThrows(IllegalArgumentException.class, () -> GroovyToYamlConverter.convert(null));
    }

    @Test public void direct_noPipelineBlock_throws() {
        assertThrows(IllegalArgumentException.class, () -> GroovyToYamlConverter.convert("node { sh 'hello' }"));
    }

    // -- Complex real-world pipelines --

    @Test public void roundTrip_dockerBuildDeploy() throws Exception {
        String yaml = new String(getClass().getResourceAsStream("/pipelines/docker-build-deploy.yaml").readAllBytes());
        assertRoundTrip(yaml);
    }

    @Test public void roundTrip_javaMavenK8s() throws Exception {
        String yaml = new String(getClass().getResourceAsStream("/pipelines/java-maven-k8s.yaml").readAllBytes());
        assertRoundTrip(yaml);
    }

    @Test public void roundTrip_minimal_resourceFile() throws Exception {
        String yaml = new String(getClass().getResourceAsStream("/pipelines/minimal.yaml").readAllBytes());
        assertRoundTrip(yaml);
    }

    // -- Docker agent single-line (bug fix: inline nested block) --

    @Test public void direct_singleLineDockerAgent_converts() {
        // User-written Groovy with single-line agent { docker { image '...' } }
        String groovy =
            "pipeline {\n" +
            "    agent { docker { image 'maven:3.8' } }\n" +
            "    stages {\n" +
            "        stage('Build') {\n" +
            "            steps {\n" +
            "                sh 'mvn package'\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("docker:"));
        assertTrue(yaml, yaml.contains("image:") && yaml.contains("maven:3.8"));
    }

    @Test public void direct_singleLineDockerAgentWithArgs_converts() {
        String groovy =
            "pipeline {\n" +
            "    agent { docker { image 'maven:3.8' args '-v /tmp:/tmp' } }\n" +
            "    stages {\n" +
            "        stage('Build') {\n" +
            "            steps {\n" +
            "                sh 'mvn package'\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("docker:"));
        assertTrue(yaml, yaml.contains("image:") && yaml.contains("maven:3.8"));
        assertTrue(yaml, yaml.contains("args:") && yaml.contains("-v /tmp:/tmp"));
    }

    // -- Properties preamble round-trip --

    @Test public void roundTrip_propertiesPreamble() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "properties:\n" +
            "  - disableConcurrentBuilds: {}\n" +
            "  - buildDiscarder:\n" +
            "      logRotator:\n" +
            "        numToKeepStr: '10'\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("properties:"));
        assertTrue(yamlBack, yamlBack.indexOf("properties:") < yamlBack.indexOf("pipeline:"));
    }

    // -- Vars round-trip --

    @Test public void roundTrip_vars() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "vars:\n" +
            "  APP_NAME: my-app\n" +
            "  MAX_RETRIES: 3\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("vars:"));
        assertTrue(yamlBack, yamlBack.contains("APP_NAME:"));
        assertTrue(yamlBack, yamlBack.indexOf("vars:") < yamlBack.indexOf("pipeline:"));
    }

    // -- Parallel stages round-trip --

    @Test public void roundTrip_parallel() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Parallel\n" +
            "      parallel:\n" +
            "        - stage: Unit\n" +
            "          steps:\n" +
            "            - sh: mvn test\n" +
            "        - stage: Lint\n" +
            "          steps:\n" +
            "            - sh: mvn checkstyle:check\n");
    }

    // -- Matrix round-trip --

    @Test public void roundTrip_matrixSimple() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: CrossPlatform\n" +
            "      matrix:\n" +
            "        axes:\n" +
            "          - axis:\n" +
            "              name: OS\n" +
            "              values:\n" +
            "                - linux\n" +
            "                - windows\n" +
            "        stages:\n" +
            "          - stage: Build\n" +
            "            steps:\n" +
            "              - sh: make\n");
    }

    // -- withCredentials round-trip --

    @Test public void roundTrip_withCredentials() throws Exception {
        assertRoundTrip(
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - withCredentials:\n" +
            "            bindings:\n" +
            "              - usernamePassword:\n" +
            "                  credentialsId: my-creds\n" +
            "                  usernameVariable: USER\n" +
            "                  passwordVariable: PASS\n" +
            "            steps:\n" +
            "              - sh: deploy.sh\n");
    }
}
