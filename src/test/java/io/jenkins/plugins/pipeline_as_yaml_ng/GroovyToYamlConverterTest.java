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

    @Test public void roundTrip_allBlocks() throws Exception {
        // The exhaustive all-blocks.yaml covers all supported YAML features.
        // Many Phase-1 wrapper steps and complex when conditions are not yet reverse-convertible
        // by GroovyToYamlConverter (see gaps.md GAP-05 through GAP-11).
        // This test asserts the one-way path (YAML -> Groovy) is complete and produces valid output.
        String yaml = new String(getClass().getResourceAsStream("/pipelines/all-blocks.yaml").readAllBytes());
        String groovyOut = groovy(yaml);
        assertNotNull("YAML must generate Groovy", groovyOut);
        assertTrue("Must contain pipeline {", groovyOut.contains("pipeline {"));
        assertTrue("Must contain @Library", groovyOut.contains("@Library"));
        assertTrue("Must contain def APP_NAME", groovyOut.contains("def APP_NAME"));
        assertTrue("Must contain properties([", groovyOut.contains("properties(["));
        assertTrue("Must contain stages {", groovyOut.contains("stages {"));
        assertTrue("Must contain if (", groovyOut.contains("if ("));
        assertTrue("Must contain try {", groovyOut.contains("try {"));
        assertTrue("Must contain while (", groovyOut.contains("while ("));
        assertTrue("Must contain switch (", groovyOut.contains("switch ("));
        assertTrue("Must contain withCredentials", groovyOut.contains("withCredentials"));
        assertTrue("Must contain post {", groovyOut.contains("post {"));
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
        assertTrue(yamlBack, yamlBack.contains("buildDiscarder:"));
        assertTrue(yamlBack, yamlBack.contains("logRotator:"));
        assertTrue(yamlBack, yamlBack.contains("numToKeepStr:"));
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

    // -- Control flow: if / else-if / else --

    @Test public void roundTrip_ifSimple() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Conditional\n" +
            "      steps:\n" +
            "        - if:\n" +
            "            condition: params.DEBUG\n" +
            "            steps:\n" +
            "              - sh: debug.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("if (params.DEBUG)"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("condition:"));
        assertTrue(yamlBack, yamlBack.contains("params.DEBUG"));
    }

    @Test public void roundTrip_ifElse() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - if:\n" +
            "            condition: params.PROD\n" +
            "            steps:\n" +
            "              - sh: deploy-prod.sh\n" +
            "            else:\n" +
            "              - sh: deploy-dev.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("if (params.PROD)"));
        assertTrue(groovyOut, groovyOut.contains("} else {"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("else:"));
    }

    @Test public void roundTrip_ifElseIf() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - if:\n" +
            "            condition: params.ENV == 'prod'\n" +
            "            steps:\n" +
            "              - sh: prod.sh\n" +
            "            elseIf:\n" +
            "              - condition: params.ENV == 'staging'\n" +
            "                steps:\n" +
            "                  - sh: staging.sh\n" +
            "            else:\n" +
            "              - sh: dev.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("if (params.ENV == 'prod')"));
        assertTrue(groovyOut, groovyOut.contains("} else if (params.ENV == 'staging')"));
        assertTrue(groovyOut, groovyOut.contains("} else {"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("elseIf:"));
        assertTrue(yamlBack, yamlBack.contains("else:"));
    }

    // -- Control flow: try / catch / finally --

    @Test public void roundTrip_tryCatch() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - try:\n" +
            "            steps:\n" +
            "              - sh: mvn test\n" +
            "            catch:\n" +
            "              variable: err\n" +
            "              steps:\n" +
            "                - echo: Test failed\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("try {"));
        assertTrue(groovyOut, groovyOut.contains("} catch (err) {"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- try:"));
        assertTrue(yamlBack, yamlBack.contains("catch:"));
        assertTrue(yamlBack, yamlBack.contains("variable: err"));
    }

    @Test public void direct_tryCatch_typedCatch() throws Exception {
        // Groovy with a typed catch: } catch (IOException e) { should round-trip with type: + variable:
        String groovySrc =
            "pipeline {\n" +
            "  agent any\n" +
            "  stages {\n" +
            "    stage('Build') {\n" +
            "      steps {\n" +
            "        try {\n" +
            "          sh 'risky.sh'\n" +
            "        } catch (IOException e) {\n" +
            "          echo 'IO error'\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "  }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovySrc);
        assertTrue(yaml, yaml.contains("type: IOException"));
        assertTrue(yaml, yaml.contains("variable: e"));
        assertFalse("should not put 'IOException e' as variable", yaml.contains("variable: IOException"));
    }

    @Test public void roundTrip_tryCatchFinally() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - try:\n" +
            "            steps:\n" +
            "              - sh: risky.sh\n" +
            "            catch:\n" +
            "              variable: e\n" +
            "              steps:\n" +
            "                - echo: caught\n" +
            "            finally:\n" +
            "              - echo: cleanup\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("try {"));
        assertTrue(groovyOut, groovyOut.contains("} catch (e) {"));
        assertTrue(groovyOut, groovyOut.contains("} finally {"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- try:"));
        assertTrue(yamlBack, yamlBack.contains("catch:"));
        assertTrue(yamlBack, yamlBack.contains("finally:"));
    }

    // -- Control flow: while --

    @Test public void roundTrip_while() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Poll\n" +
            "      steps:\n" +
            "        - while:\n" +
            "            condition: counter < 10\n" +
            "            steps:\n" +
            "              - sleep: 5\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("while (counter < 10)"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- while:"));
        assertTrue(yamlBack, yamlBack.contains("condition:"));
        assertTrue(yamlBack, yamlBack.contains("counter"));
    }

    // -- Control flow: each --

    @Test public void roundTrip_each() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items: services\n" +
            "            as: svc\n" +
            "            steps:\n" +
            "              - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("services.each { svc ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("items: services"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_paramForm_roundTrip() throws Exception {
        // param: form generates params.X.tokenize(',').each {} - converter recovers each: with raw items string
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items:\n" +
            "              param: SRVC\n" +
            "              tokenize: \",\"\n" +
            "            as: svc\n" +
            "            steps:\n" +
            "              - sh: deploy.sh ${svc}\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("params.SRVC.tokenize(',').each { svc ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        // converter emits the raw Groovy expression as items: string (string form is valid)
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("items: params.SRVC.tokenize"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_yamlList_roundTrip() throws Exception {
        // YAML list form generates ['a','b','c'].each {} - converter recovers each: cleanly
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items: [api, ui, worker]\n" +
            "            as: svc\n" +
            "            steps:\n" +
            "              - sh: deploy.sh ${svc}\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("['api', 'ui', 'worker'].each { svc ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_tokenize_pipeDelimiter_roundTrip() throws Exception {
        // | is a Java regex metachar - tokenize emits it safely; converter round-trips as raw string
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items:\n" +
            "              param: SVC\n" +
            "              tokenize: \"|\"\n" +
            "            as: svc\n" +
            "            steps:\n" +
            "              - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("params.SVC.tokenize('|').each { svc ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("items: params.SVC.tokenize('|')"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
        // Re-parse the converted YAML and verify it produces the same Groovy
        String groovyOut2 = groovy(yamlBack);
        assertTrue(groovyOut2, groovyOut2.contains("params.SVC.tokenize('|').each { svc ->"));
    }

    @Test public void each_tokenize_envForm_roundTrip() throws Exception {
        // env: form with tokenize: uses tokenize() - round-trips as raw string form
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items:\n" +
            "              env: MODULES\n" +
            "              tokenize: \":\"\n" +
            "            as: m\n" +
            "            steps:\n" +
            "              - sh: build.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("env.MODULES.tokenize(':').each { m ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("items: env.MODULES.tokenize"));
        assertTrue(yamlBack, yamlBack.contains("as: m"));
        String groovyOut2 = groovy(yamlBack);
        assertTrue(groovyOut2, groovyOut2.contains("env.MODULES.tokenize(':').each { m ->"));
    }

    @Test public void roundTrip_eachStageLevel() throws Exception {
        // each: at stage level wraps stages in .each {} and converts back with each: + stages:
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - each:\n" +
            "        items: \"['api', 'web']\"\n" +
            "        as: svc\n" +
            "      stages:\n" +
            "        - stage: \"Deploy ${svc}\"\n" +
            "          steps:\n" +
            "            - sh: \"deploy.sh ${svc}\"\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("['api', 'web'].each { svc ->"));
        assertTrue(groovyOut, groovyOut.contains("stage(\"Deploy ${svc}\")"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("items:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
        assertTrue(yamlBack, yamlBack.contains("stages:"));
    }

    @Test public void roundTrip_each_rawStringItems() throws Exception {
        // raw string items round-trips faithfully (no quoting distortion)
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items: services\n" +
            "            as: svc\n" +
            "            steps:\n" +
            "              - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("services.each { svc ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        // Must round-trip back with same plain items value
        assertTrue(yamlBack, yamlBack.contains("items: services"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
        // Re-parse and regenerate must produce same Groovy
        String groovyOut2 = groovy(yamlBack);
        assertTrue(groovyOut2, groovyOut2.contains("services.each { svc ->"));
    }

    @Test public void roundTrip_each_defaultVar() throws Exception {
        // each: with no as: → uses "it" as default variable
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      steps:\n" +
            "        - each:\n" +
            "            items: [x, y]\n" +
            "            steps:\n" +
            "              - echo: done\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains(".each { it ->"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: it"));
    }

    @Test public void roundTrip_eachStageLevel_nestedEach() throws Exception {
        // nested each: at stage level — outer wraps inner, both convert back
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - each:\n" +
            "        items: [api, ui]\n" +
            "        as: svc\n" +
            "      stages:\n" +
            "        - each:\n" +
            "            items: [v1, v2]\n" +
            "            as: ver\n" +
            "          stages:\n" +
            "            - stage: \"Deploy ${svc}-${ver}\"\n" +
            "              steps:\n" +
            "                - sh: \"deploy.sh ${svc} ${ver}\"\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("['api', 'ui'].each { svc ->"));
        assertTrue(groovyOut, groovyOut.contains("['v1', 'v2'].each { ver ->"));
        assertTrue(groovyOut, groovyOut.contains("stage(\"Deploy ${svc}-${ver}\")"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        // Both each: blocks must appear in the converted YAML
        int firstEach = yamlBack.indexOf("- each:");
        assertTrue("outer each: not found", firstEach >= 0);
        int secondEach = yamlBack.indexOf("- each:", firstEach + 1);
        assertTrue("nested each: not found", secondEach >= 0);
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
        assertTrue(yamlBack, yamlBack.contains("as: ver"));
    }

    @Test public void roundTrip_eachStageLevel_withSteps() throws Exception {
        // stage-level each: with steps: (not stages:) — converter must handle both children
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - each:\n" +
            "        items: [a, b]\n" +
            "        as: x\n" +
            "      steps:\n" +
            "        - sh: run ${x}\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("['a', 'b'].each { x ->"));
        assertTrue(groovyOut, groovyOut.contains("steps {"));
    }

    @Test public void roundTrip_whenBeforeInput() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: S\n" +
            "      when:\n" +
            "        beforeInput: true\n" +
            "        branch: main\n" +
            "      steps:\n" +
            "        - echo: hi\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("beforeInput true"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("beforeInput: true"));
        assertTrue(yamlBack, yamlBack.contains("branch: main"));
    }

    // -- Control flow: switch --

    @Test public void roundTrip_switch() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - switch:\n" +
            "            on: params.ENV\n" +
            "            cases:\n" +
            "              - case: dev\n" +
            "                steps:\n" +
            "                  - sh: deploy-dev.sh\n" +
            "              - case: prod\n" +
            "                steps:\n" +
            "                  - sh: deploy-prod.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("switch (params.ENV)"));
        assertTrue(groovyOut, groovyOut.contains("case 'dev':"));
        assertTrue(groovyOut, groovyOut.contains("case 'prod':"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- switch:"));
        assertTrue(yamlBack, yamlBack.contains("on:"));
        assertTrue(yamlBack, yamlBack.contains("cases:"));
        assertTrue(yamlBack, yamlBack.contains("case: dev"));
        assertTrue(yamlBack, yamlBack.contains("case: prod"));
    }

    @Test public void roundTrip_switchWithDefault() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Route\n" +
            "      steps:\n" +
            "        - switch:\n" +
            "            on: params.REGION\n" +
            "            cases:\n" +
            "              - case: us\n" +
            "                steps:\n" +
            "                  - sh: deploy-us.sh\n" +
            "            default:\n" +
            "              - error: Unknown region\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("switch (params.REGION)"));
        assertTrue(groovyOut, groovyOut.contains("default:"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- switch:"));
        assertTrue(yamlBack, yamlBack.contains("default:"));
    }

    // -- Switch: fall-through cases and continue-as-terminator --

    @Test public void direct_switch_fallThrough() {
        // case 'staging': case 'preprod': sh ... break
        // Expected YAML: staging has NO steps (pure fall-through label), preprod has the steps.
        String groovy =
            "pipeline {\n" +
            "    agent any\n" +
            "    stages {\n" +
            "        stage('Deploy') {\n" +
            "            steps {\n" +
            "                switch (params.ENV) {\n" +
            "                    case 'staging':\n" +
            "                    case 'preprod':\n" +
            "                        sh 'deploy-staging.sh'\n" +
            "                        break\n" +
            "                    default:\n" +
            "                        sh 'deploy-dev.sh'\n" +
            "                }\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("- switch:"));
        assertTrue(yaml, yaml.contains("case: staging"));
        assertTrue(yaml, yaml.contains("case: preprod"));
        assertTrue(yaml, yaml.contains("deploy-staging.sh"));
        assertTrue(yaml, yaml.contains("default:"));
        // staging is a fall-through label: no 'steps:' key should appear between it and preprod
        int stagingIdx  = yaml.indexOf("case: staging");
        int preprodIdx  = yaml.indexOf("case: preprod");
        assertTrue("staging must precede preprod", stagingIdx < preprodIdx);
        String between = yaml.substring(stagingIdx + "case: staging".length(), preprodIdx);
        assertFalse("staging must not have steps (fall-through label): " + between,
                between.contains("steps:"));
        // terminator: continue must NOT appear (break is the default, not emitted)
        assertFalse(yaml, yaml.contains("terminator:"));
    }

    @Test public void direct_switch_continueAsTerminator() {
        // 'continue' exits the case and continues the enclosing loop.
        // Must produce 'terminator: continue' in YAML for the prod case.
        String groovy =
            "pipeline {\n" +
            "    agent any\n" +
            "    stages {\n" +
            "        stage('Deploy') {\n" +
            "            steps {\n" +
            "                switch (params.ENV) {\n" +
            "                    case 'prod':\n" +
            "                        sh 'deploy-prod.sh'\n" +
            "                        continue\n" +
            "                    case 'dev':\n" +
            "                        sh 'deploy-dev.sh'\n" +
            "                        break\n" +
            "                }\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("case: prod"));
        assertTrue(yaml, yaml.contains("deploy-prod.sh"));
        assertTrue(yaml, yaml.contains("case: dev"));
        assertTrue(yaml, yaml.contains("deploy-dev.sh"));
        // 'continue' must not appear as a step
        assertFalse(yaml, yaml.contains("- continue"));
        // prod case must carry terminator: continue
        int prodIdx = yaml.indexOf("case: prod");
        int devIdx  = yaml.indexOf("case: dev");
        String prodSection = yaml.substring(prodIdx, devIdx);
        assertTrue("prod case must emit terminator: continue: " + prodSection,
                prodSection.contains("terminator: continue"));
        // dev case must NOT have terminator (break is the default)
        String devSection = yaml.substring(devIdx);
        assertFalse("dev case must not emit terminator for break: " + devSection,
                devSection.contains("terminator:"));
    }

    @Test public void direct_switch_fallThroughWithContinue() {
        // fall-through case 'staging' into 'preprod' which terminates with continue
        String groovy =
            "pipeline {\n" +
            "    agent any\n" +
            "    stages {\n" +
            "        stage('Deploy') {\n" +
            "            steps {\n" +
            "                switch (params.ENV) {\n" +
            "                    case 'prod':\n" +
            "                        sh 'deploy-prod.sh'\n" +
            "                        continue\n" +
            "                    case 'staging':\n" +
            "                    case 'preprod':\n" +
            "                        sh 'deploy-staging.sh'\n" +
            "                        break\n" +
            "                    default:\n" +
            "                        sh 'deploy-dev.sh'\n" +
            "                }\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "}\n";
        String yaml = GroovyToYamlConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("case: prod"));
        assertTrue(yaml, yaml.contains("case: staging"));
        assertTrue(yaml, yaml.contains("case: preprod"));
        assertTrue(yaml, yaml.contains("default:"));
        // prod uses continue
        int prodIdx     = yaml.indexOf("case: prod");
        int stagingIdx  = yaml.indexOf("case: staging");
        String prodSection = yaml.substring(prodIdx, stagingIdx);
        assertTrue("prod must have terminator: continue", prodSection.contains("terminator: continue"));
        // staging is a fall-through label - no steps
        int preprodIdx  = yaml.indexOf("case: preprod");
        String betweenStagingPreprod = yaml.substring(stagingIdx + "case: staging".length(), preprodIdx);
        assertFalse("staging must not have steps", betweenStagingPreprod.contains("steps:"));
        // preprod uses break (default) - no terminator key
        int defaultIdx  = yaml.indexOf("default:");
        String preprodSection = yaml.substring(preprodIdx, defaultIdx);
        assertFalse("preprod must not emit terminator for break", preprodSection.contains("terminator:"));
        // nothing leaks as raw steps
        assertFalse(yaml, yaml.contains("- continue"));
        assertFalse(yaml, yaml.contains("- break"));
    }

    // -- GAP-05: waitUntil condition --

    @Test public void roundTrip_waitUntil() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Poll\n" +
            "      steps:\n" +
            "        - waitUntil:\n" +
            "            quiet: true\n" +
            "            initialRecurrencePeriod: 250\n" +
            "            condition:\n" +
            "              sh:\n" +
            "                script: ./check.sh\n" +
            "                returnStatus: true\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("waitUntil("));
        assertTrue(groovyOut, groovyOut.contains("quiet: true"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- waitUntil:"));
        assertTrue(yamlBack, yamlBack.contains("condition:"));
        assertTrue(yamlBack, yamlBack.contains("quiet:"));
        assertTrue(yamlBack, yamlBack.contains("initialRecurrencePeriod:"));
        assertFalse("condition must not appear as list under steps:", yamlBack.contains("steps:\n              - sh:"));
    }

    // -- GAP-06: withCredentials converter --

    @Test public void direct_withCredentials_bindings_present() throws Exception {
        // Verify the converter emits bindings: when converting withCredentials Groovy
        String yamlIn =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - withCredentials:\n" +
            "            bindings:\n" +
            "              - string:\n" +
            "                  variable: MY_TOKEN\n" +
            "                  credentialsId: my-creds-id\n" +
            "            steps:\n" +
            "              - sh: use-creds.sh\n";
        String groovyOut = groovy(yamlIn);
        assertTrue(groovyOut, groovyOut.contains("withCredentials("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withCredentials:"));
        assertTrue(yamlBack, yamlBack.contains("bindings:"));
        assertTrue(yamlBack, yamlBack.contains("string:"));
        assertTrue(yamlBack, yamlBack.contains("MY_TOKEN"));
    }

    // -- GAP-11: node() step --

    @Test public void roundTrip_node() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - node:\n" +
            "            label: linux\n" +
            "            steps:\n" +
            "              - sh: build.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("node('linux')"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- node:"));
        assertTrue(yamlBack, yamlBack.contains("label: linux"));
        assertFalse("must not emit path: for node", yamlBack.contains("path: linux"));
    }

    // -- GAP-07: Phase-1 wrapper steps --

    @Test public void roundTrip_sshAgent() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Clone\n" +
            "      steps:\n" +
            "        - sshagent:\n" +
            "            credentials:\n" +
            "              - my-ssh-key\n" +
            "            steps:\n" +
            "              - sh: git clone git@github.com:org/repo.git\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("sshagent("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- sshagent:"));
        assertTrue(yamlBack, yamlBack.contains("credentials:"));
        assertTrue(yamlBack, yamlBack.contains("- my-ssh-key"));
    }

    @Test public void roundTrip_ansiColor() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - ansiColor:\n" +
            "            colorMapName: xterm\n" +
            "            steps:\n" +
            "              - sh: build.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("ansiColor("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- ansiColor:"));
        assertTrue(yamlBack, yamlBack.contains("colorMapName: xterm"));
        assertFalse("must not emit path: for ansiColor", yamlBack.contains("path: xterm"));
    }

    @Test public void roundTrip_configFileProvider() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - configFileProvider:\n" +
            "            managedFiles:\n" +
            "              - fileId: settings-xml\n" +
            "                variable: MAVEN_SETTINGS\n" +
            "            steps:\n" +
            "              - sh: mvn deploy\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("configFileProvider("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- configFileProvider:"));
        assertTrue(yamlBack, yamlBack.contains("managedFiles:"));
        assertTrue(yamlBack, yamlBack.contains("fileId: settings-xml"));
        assertTrue(yamlBack, yamlBack.contains("variable: MAVEN_SETTINGS"));
    }

    @Test public void roundTrip_timestamps() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - timestamps:\n" +
            "            steps:\n" +
            "              - sh: build.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("timestamps"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- timestamps:"));
        assertTrue(yamlBack, yamlBack.contains("steps:"));
    }

    @Test public void roundTrip_container() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - container:\n" +
            "            name: golang\n" +
            "            steps:\n" +
            "              - sh: go build\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("container('golang')"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- container:"));
        assertTrue(yamlBack, yamlBack.contains("name: golang"));
        assertFalse("must not emit path: for container", yamlBack.contains("path: golang"));
    }

    @Test public void roundTrip_withChecks() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - withChecks:\n" +
            "            name: My Check\n" +
            "            steps:\n" +
            "              - sh: run-checks.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("withChecks("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withChecks:"));
        assertTrue(yamlBack, yamlBack.contains("name:"));
        assertFalse("must not emit path: for withChecks", yamlBack.contains("path:"));
    }

    @Test public void roundTrip_withDockerContainer() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - withDockerContainer:\n" +
            "            image: maven:3.8\n" +
            "            steps:\n" +
            "              - sh: mvn package\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("docker.image("));
        assertTrue(groovyOut, groovyOut.contains(".inside("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withDockerContainer:"));
        assertTrue(yamlBack, yamlBack.contains("image:"));
        assertTrue(yamlBack, yamlBack.contains("maven"));
        assertTrue(yamlBack, yamlBack.contains("steps:"));
    }

    @Test public void roundTrip_withDockerRegistry() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Push\n" +
            "      steps:\n" +
            "        - withDockerRegistry:\n" +
            "            url: https://registry.example.com\n" +
            "            credentialsId: registry-creds\n" +
            "            steps:\n" +
            "              - sh: docker push myimage\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("withDockerRegistry("));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withDockerRegistry:"));
        assertTrue(yamlBack, yamlBack.contains("url:"));
        assertTrue(yamlBack, yamlBack.contains("credentialsId:"));
    }

    // -- GAP-07 supplementary: warnError, withMaven, lock, withSonarQubeEnv --

    @Test public void roundTrip_warnError_messageOnly() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - warnError:\n" +
            "            message: This step may fail\n" +
            "            steps:\n" +
            "              - sh: flaky.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("warnError("));
        assertTrue(groovyOut, groovyOut.contains("This step may fail"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- warnError:"));
        assertTrue(yamlBack, yamlBack.contains("message:"));
        assertTrue(yamlBack, yamlBack.contains("This step may fail"));
    }

    @Test public void roundTrip_warnError_withCatchInterruptions() throws Exception {
        // Generator emits: warnError('msg', catchInterruptions: false)
        // This was the bug: message was dropped because parseNamedArgs skips positional args
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - warnError:\n" +
            "            message: This step may fail\n" +
            "            catchInterruptions: false\n" +
            "            steps:\n" +
            "              - sh: flaky.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("warnError("));
        assertTrue(groovyOut, groovyOut.contains("This step may fail"));
        assertTrue(groovyOut, groovyOut.contains("catchInterruptions: false"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- warnError:"));
        assertTrue("message must be present after converter (was lost before fix)",
                   yamlBack.contains("message:"));
        assertTrue(yamlBack, yamlBack.contains("This step may fail"));
        assertTrue(yamlBack, yamlBack.contains("catchInterruptions:"));
    }

    @Test public void roundTrip_withMaven() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Build\n" +
            "      steps:\n" +
            "        - withMaven:\n" +
            "            maven: Maven 3.9\n" +
            "            jdk: JDK 17\n" +
            "            mavenSettingsConfig: my-settings\n" +
            "            steps:\n" +
            "              - sh: mvn clean verify\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("withMaven("));
        assertTrue(groovyOut, groovyOut.contains("maven:"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withMaven:"));
        assertTrue(yamlBack, yamlBack.contains("maven:"));
        assertTrue(yamlBack, yamlBack.contains("jdk:"));
        assertTrue(yamlBack, yamlBack.contains("mavenSettingsConfig:"));
    }

    @Test public void roundTrip_lock_byResource() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - lock:\n" +
            "            resource: deploy-slot\n" +
            "            quantity: 1\n" +
            "            steps:\n" +
            "              - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("lock("));
        assertTrue(groovyOut, groovyOut.contains("resource:"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- lock:"));
        assertTrue(yamlBack, yamlBack.contains("resource:"));
        assertTrue(yamlBack, yamlBack.contains("deploy-slot"));
    }

    @Test public void roundTrip_lock_byLabel() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: GPU\n" +
            "      steps:\n" +
            "        - lock:\n" +
            "            label: gpu-node\n" +
            "            quantity: 2\n" +
            "            steps:\n" +
            "              - sh: gpu-job.sh\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("lock("));
        assertTrue(groovyOut, groovyOut.contains("label:"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- lock:"));
        assertTrue(yamlBack, yamlBack.contains("label:"));
        assertTrue(yamlBack, yamlBack.contains("gpu-node"));
    }

    @Test public void roundTrip_withSonarQubeEnv() throws Exception {
        String yaml =
            "schemaVersion: 1\n" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Analysis\n" +
            "      steps:\n" +
            "        - withSonarQubeEnv:\n" +
            "            installationName: SonarQube\n" +
            "            steps:\n" +
            "              - sh: mvn sonar:sonar\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("withSonarQubeEnv("));
        assertTrue(groovyOut, groovyOut.contains("SonarQube"));
        String yamlBack = GroovyToYamlConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withSonarQubeEnv:"));
        assertTrue(yamlBack, yamlBack.contains("installationName:"));
        assertTrue(yamlBack, yamlBack.contains("SonarQube"));
        assertFalse("must not emit path: for withSonarQubeEnv", yamlBack.contains("path:"));
    }
}
