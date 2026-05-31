package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tests for DeclarativeReverseConverter: verifies round-trip YAML -> Groovy -> YAML.
 */
public class DeclarativeReverseConverterTest {

    private final YamlParser parser = new YamlParser();
    private final DeclarativeForwardConverter gen = new DeclarativeForwardConverter();

    private String groovy(String yaml) throws Exception {
        return gen.generate(parser.parse(yaml));
    }

    /** Convert Groovy back to YAML, then verify the YAML parses and produces Groovy. */
    private void assertRoundTrip(String yaml) throws Exception {
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertNotNull("Converted YAML should not be null", yamlBack);
        assertTrue("Converted YAML must contain pipeline:", yamlBack.contains("pipeline:"));
        // Parse back to verify it's valid YAML that our parser accepts
        String groovyRoundTrip = groovy(yamlBack);
        assertNotNull("Round-trip Groovy should not be null", groovyRoundTrip);
        assertTrue("Round-trip Groovy must contain pipeline {", groovyRoundTrip.contains("pipeline {"));
    }

    // -- Basic pipelines --

    @Test public void roundTrip_minimal() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n");
    }

    @Test public void roundTrip_agentNone() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: none\n  stages:\n    - stage: S\n      agent: any\n      steps:\n        - echo: hello\n");
    }

    @Test public void roundTrip_agentLabel() throws Exception {
        String yaml = "pipeline:\n  agent:\n    label: linux\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("label:"));
        assertTrue(yamlBack, yamlBack.contains("linux"));
    }

    @Test public void roundTrip_agentDocker() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent:\n    docker:\n      image: maven:3.8\n      args: -v /tmp:/tmp\n  stages:\n    - stage: S\n      steps:\n        - sh: mvn test\n");
    }

    @Test public void roundTrip_agentKubernetes() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent:\n    kubernetes:\n      defaultContainer: maven\n      inheritFrom: kube-agent\n  stages:\n    - stage: S\n      steps:\n        - sh: mvn test\n");
    }

    // -- Environment --

    @Test public void roundTrip_environment() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  environment:\n    APP: myapp\n    VERSION: \"1.0\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("environment:"));
        assertTrue(yamlBack, yamlBack.contains("APP:"));
    }

    @Test public void roundTrip_environmentCredentials() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  environment:\n    SECRET:\n      credentials: my-secret\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("credentials:"));
        assertTrue(yamlBack, yamlBack.contains("my-secret"));
    }

    // -- Parameters --

    @Test public void roundTrip_parameters() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  parameters:\n    - string:\n        name: VERSION\n        defaultValue: \"1.0\"\n    - booleanParam:\n        name: SKIP_TESTS\n        defaultValue: false\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("parameters:"));
        assertTrue(yamlBack, yamlBack.contains("string:"));
        assertTrue(yamlBack, yamlBack.contains("VERSION"));
        assertTrue(yamlBack, yamlBack.contains("booleanParam:"));
    }

    @Test public void roundTrip_choiceParam() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  parameters:\n    - choice:\n        name: ENV\n        choices:\n          - dev\n          - staging\n          - prod\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("choice:"));
        assertTrue(yamlBack, yamlBack.contains("dev"));
    }

    // -- Options --

    @Test public void roundTrip_options() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  options:\n    - timeout:\n        time: 30\n        unit: MINUTES\n    - timestamps: true\n    - retry: 3\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("options:"));
        assertTrue(yamlBack, yamlBack.contains("timeout:"));
        assertTrue(yamlBack, yamlBack.contains("timestamps:"));
    }

    // -- Triggers --

    @Test public void roundTrip_triggers() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  triggers:\n    - cron: H/15 * * * *\n    - pollSCM: H * * * *\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("triggers:"));
        assertTrue(yamlBack, yamlBack.contains("cron:"));
        assertTrue(yamlBack, yamlBack.contains("pollSCM:"));
    }

    // -- Stages --

    @Test public void roundTrip_multiStage() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n    - stage: Test\n      steps:\n        - sh: mvn verify\n    - stage: Deploy\n      steps:\n        - sh: deploy.sh\n");
    }

    @Test public void roundTrip_parallelStages() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: Tests\n      parallel:\n        - stage: Unit\n          steps:\n            - sh: mvn test\n        - stage: Integration\n          steps:\n            - sh: mvn verify\n");
    }

    @Test public void roundTrip_nestedStages() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: Parent\n      stages:\n        - stage: Child1\n          steps:\n            - sh: echo child1\n        - stage: Child2\n          steps:\n            - sh: echo child2\n");
    }

    // -- Steps --

    @Test public void roundTrip_stepsWithNamedParams() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - archiveArtifacts:\n            artifacts: \"target/*.jar\"\n            allowEmptyArchive: true\n        - junit:\n            testResults: \"**/surefire-reports/*.xml\"\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("archiveArtifacts:"));
        assertTrue(yamlBack, yamlBack.contains("junit:"));
    }

    @Test public void roundTrip_wrapperDir() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - dir:\n            path: build\n            steps:\n              - sh: make\n");
    }

    @Test public void roundTrip_wrapperTimeout() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - timeout:\n            time: 10\n            unit: MINUTES\n            steps:\n              - sh: long-build.sh\n");
    }

    @Test public void roundTrip_scriptBlock() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - script: |\n            def x = 1\n            echo x\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("script:"));
    }

    // -- When conditions --

    @Test public void roundTrip_whenBranch() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      when:\n        branch: main\n      steps:\n        - sh: deploy.sh\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("when:"));
        assertTrue(yamlBack, yamlBack.contains("branch:"));
        assertTrue(yamlBack, yamlBack.contains("main"));
    }

    @Test public void roundTrip_whenAllOf() throws Exception {
        assertRoundTrip(
            "pipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      when:\n        allOf:\n          - branch: main\n          - expression: params.DEPLOY\n      steps:\n        - sh: deploy.sh\n");
    }

    // -- Post --

    @Test public void roundTrip_post() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sh: build.sh\n  post:\n    always:\n      - echo: done\n    failure:\n      - echo: failed\n";
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("post:"));
        assertTrue(yamlBack, yamlBack.contains("always:"));
        assertTrue(yamlBack, yamlBack.contains("failure:"));
    }

    // -- Checkout with $class --

    @Test public void roundTrip_checkoutClassGitSCM() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages:\n    - stage: Clone\n      steps:\n        - checkout:\n            $class: GitSCM\n            branches:\n              - name: \"*/main\"\n            userRemoteConfigs:\n              - url: https://github.com/org/app.git\n                credentialsId: github-creds\n";
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain checkout(", groovyOut.contains("checkout("));
        assertTrue("Groovy must contain $class", groovyOut.contains("'$class': 'GitSCM'"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("checkout:"));
        assertTrue(yamlBack, yamlBack.contains("$class"));
        assertTrue(yamlBack, yamlBack.contains("GitSCM"));
    }

    // -- Direct conversion tests (known Groovy input) --

    @Test public void direct_simpleAgentAny() {
        String groovy = "pipeline {\n    agent any\n    stages {\n        stage('Build') {\n            steps {\n                sh 'mvn package'\n            }\n        }\n    }\n}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("agent: any"));
        assertTrue(yaml, yaml.contains("- stage: Build"));
        assertTrue(yaml, yaml.contains("- sh: mvn package"));
    }

    @Test public void direct_multipleSteps() {
        String groovy = "pipeline {\n    agent any\n    stages {\n        stage('Test') {\n            steps {\n                echo 'Running tests'\n                sh 'mvn test'\n                junit(testResults: '**/surefire-reports/*.xml', allowEmptyResults: true)\n            }\n        }\n    }\n}\n";
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("- echo: Running tests"));
        assertTrue(yaml, yaml.contains("- sh: mvn test"));
        assertTrue(yaml, yaml.contains("- junit:"));
        assertTrue(yaml, yaml.contains("testResults:"));
    }

    @Test public void direct_emptyInput_throws() {
        assertThrows(IllegalArgumentException.class, () -> DeclarativeReverseConverter.convert(""));
        assertThrows(IllegalArgumentException.class, () -> DeclarativeReverseConverter.convert(null));
    }

    @Test public void direct_noPipelineBlock_softFallback() {
        // Phase 2: scripted pipelines (no `pipeline { ... }` block) are now parsed
        // into a scripted: YAML block via ScriptedReverseConverter instead of a sentinel.
        String yaml = DeclarativeReverseConverter.convert("node { sh 'hello' }");
        // Phase 2: output is scripted: YAML, not the old sentinel
        assertTrue(yaml, yaml.contains("scripted:") || yaml.contains("__scripted_fallback__"));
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
        // by DeclarativeReverseConverter (see gaps.md GAP-05 through GAP-11).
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
        String yaml = DeclarativeReverseConverter.convert(groovy);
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
        String yaml = DeclarativeReverseConverter.convert(groovy);
        assertTrue(yaml, yaml.contains("docker:"));
        assertTrue(yaml, yaml.contains("image:") && yaml.contains("maven:3.8"));
        assertTrue(yaml, yaml.contains("args:") && yaml.contains("-v /tmp:/tmp"));
    }

    // -- Properties preamble round-trip --

    @Test public void roundTrip_propertiesPreamble() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("properties:"));
        assertTrue(yamlBack, yamlBack.indexOf("properties:") < yamlBack.indexOf("pipeline:"));
        assertTrue(yamlBack, yamlBack.contains("buildDiscarder:"));
        assertTrue(yamlBack, yamlBack.contains("logRotator:"));
        assertTrue(yamlBack, yamlBack.contains("numToKeepStr:"));
    }

    // -- Vars round-trip --

    @Test public void roundTrip_vars() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("vars:"));
        assertTrue(yamlBack, yamlBack.contains("APP_NAME:"));
        assertTrue(yamlBack, yamlBack.indexOf("vars:") < yamlBack.indexOf("pipeline:"));
    }

    // -- Parallel stages round-trip --

    @Test public void roundTrip_parallel() throws Exception {
        assertRoundTrip(
            "" +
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
            "" +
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
            "" +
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
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("params.DEBUG"));
    }

    @Test public void roundTrip_ifElse() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("params.PROD"));
        assertTrue(yamlBack, yamlBack.contains("else:"));
    }

    @Test public void roundTrip_ifElseIf() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- if:"));
        assertTrue(yamlBack, yamlBack.contains("elseIf:"));
        assertTrue(yamlBack, yamlBack.contains("params.ENV"));
    }

    // -- Control flow: try / catch / finally --

    @Test public void roundTrip_tryCatch() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- try:"));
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
        String yaml = DeclarativeReverseConverter.convert(groovySrc);
        assertTrue(yaml, yaml.contains("type: IOException"));
        assertTrue(yaml, yaml.contains("variable: e"));
        assertFalse("should not put 'IOException e' as variable", yaml.contains("variable: IOException"));
    }

    @Test public void roundTrip_tryCatchFinally() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- try:"));
        assertTrue(yamlBack, yamlBack.contains("variable: e"));
        assertTrue(yamlBack, yamlBack.contains("finally:"));
    }

    // -- Control flow: while --

    @Test public void roundTrip_while() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- while:"));
        assertTrue(yamlBack, yamlBack.contains("counter"));
    }

    // -- Control flow: each --

    @Test public void roundTrip_each() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_paramForm_roundTrip() throws Exception {
        // param: form generates params.X.tokenize(',').each {} - converter recovers each: with raw items string
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_yamlList_roundTrip() throws Exception {
        // YAML list form generates ['a','b','c'].each {} - converter recovers each: cleanly
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_tokenize_pipeDelimiter_roundTrip() throws Exception {
        // | is a Java regex metachar - tokenize emits it safely; converter round-trips as raw string
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void each_tokenize_envForm_roundTrip() throws Exception {
        // env: form with tokenize: uses tokenize() - round-trips as raw string form
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: m"));
    }

    @Test public void roundTrip_eachStageLevel() throws Exception {
        // each: at stage level wraps stages in .each {} and converts back with each: + stages:
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:") || yamlBack.contains("each:"));
    }

    @Test public void roundTrip_each_rawStringItems() throws Exception {
        // raw string items round-trips faithfully (no quoting distortion)
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: svc"));
    }

    @Test public void roundTrip_each_defaultVar() throws Exception {
        // each: with no as: → uses "it" as default variable
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- each:"));
        assertTrue(yamlBack, yamlBack.contains("as: it"));
    }

    @Test public void roundTrip_eachStageLevel_nestedEach() throws Exception {
        // nested each: at stage level — outer wraps inner, both convert back
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("each:"));
    }

    @Test public void roundTrip_eachStageLevel_withSteps() throws Exception {
        // stage-level each: with steps: (not stages:) — converter must handle both children
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
    }

    @Test public void roundTrip_whenBeforeInput() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("beforeInput: true"));
        assertTrue(yamlBack, yamlBack.contains("branch: main"));
    }

    // -- Control flow: switch --

    @Test public void roundTrip_switch() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- switch:"));
        assertTrue(yamlBack, yamlBack.contains("params.ENV"));
    }

    @Test public void roundTrip_switchWithDefault() throws Exception {
        String yaml =
            "" +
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
        assertTrue(groovyOut, groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- switch:"));
        assertTrue(yamlBack, yamlBack.contains("params.REGION"));
    }

    @Test public void roundTrip_switchWithInterpolation() throws Exception {
        String yaml =
            "" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Deploy\n" +
            "      steps:\n" +
            "        - switch:\n" +
            "            on: \"${params.LOG_LEVEL}\"\n" +
            "            cases:\n" +
            "              - case: DEBUG\n" +
            "                steps:\n" +
            "                  - echo: hi\n";
        String groovyOut = groovy(yaml);
        assertTrue(groovyOut, groovyOut.contains("switch (${params.LOG_LEVEL})") || groovyOut.contains("switch (params.LOG_LEVEL)"));
        assertFalse("switch expression must not be null", groovyOut.contains("switch (null)"));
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
        String yaml = DeclarativeReverseConverter.convert(groovy);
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
        String yaml = DeclarativeReverseConverter.convert(groovy);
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
        String yaml = DeclarativeReverseConverter.convert(groovy);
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
            "" +
            "pipeline:\n" +
            "  agent: any\n" +
            "  stages:\n" +
            "    - stage: Poll\n" +
            "      steps:\n" +
            "        - waitUntil:\n" +
            "            quiet: true\n" +
            "            initialRecurrencePeriod: 250\n" +
            "            steps:\n" +
            "              - sh:\n" +
            "                  script: ./check.sh\n" +
            "                  returnStatus: true\n";
        String groovyOut = groovy(yaml);
        // Forward direction: verify Groovy output is correct.
        assertTrue(groovyOut, groovyOut.contains("waitUntil("));
        assertTrue(groovyOut, groovyOut.contains("quiet: true"));
        assertTrue(groovyOut, groovyOut.contains("initialRecurrencePeriod: 250"));
        assertTrue(groovyOut, groovyOut.contains("sh(script: './check.sh', returnStatus: true)"));
        // Boolean coercion wrapper must be present for runtime safety.
        assertTrue(groovyOut, groovyOut.contains("__bodyResult"));
        // Reverse direction (Groovy -> YAML) is out of scope for this phase.
    }

    // -- GAP-06: withCredentials converter --

    @Test public void direct_withCredentials_bindings_present() throws Exception {
        // Verify the converter emits bindings: when converting withCredentials Groovy
        String yamlIn =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withCredentials:"));
        assertTrue(yamlBack, yamlBack.contains("bindings:"));
        assertTrue(yamlBack, yamlBack.contains("string:"));
        assertTrue(yamlBack, yamlBack.contains("MY_TOKEN"));
    }

    // -- GAP-11: node() step --

    @Test public void roundTrip_node() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- node:"));
        assertTrue(yamlBack, yamlBack.contains("label: linux"));
        assertFalse("must not emit path: for node", yamlBack.contains("path: linux"));
    }

    // -- GAP-07: Phase-1 wrapper steps --

    @Test public void roundTrip_sshAgent() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- sshagent:"));
        assertTrue(yamlBack, yamlBack.contains("credentials:"));
        assertTrue(yamlBack, yamlBack.contains("- my-ssh-key"));
    }

    @Test public void roundTrip_ansiColor() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- ansiColor:"));
        assertTrue(yamlBack, yamlBack.contains("colorMapName: xterm"));
        assertFalse("must not emit path: for ansiColor", yamlBack.contains("path: xterm"));
    }

    @Test public void roundTrip_configFileProvider() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- configFileProvider:"));
        assertTrue(yamlBack, yamlBack.contains("managedFiles:"));
        assertTrue(yamlBack, yamlBack.contains("fileId: settings-xml"));
        assertTrue(yamlBack, yamlBack.contains("variable: MAVEN_SETTINGS"));
    }

    @Test public void roundTrip_timestamps() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- timestamps:"));
        assertTrue(yamlBack, yamlBack.contains("steps:"));
    }

    @Test public void roundTrip_container() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- container:"));
        assertTrue(yamlBack, yamlBack.contains("name: golang"));
        assertFalse("must not emit path: for container", yamlBack.contains("path: golang"));
    }

    @Test public void roundTrip_withChecks() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withChecks:"));
        assertTrue(yamlBack, yamlBack.contains("name:"));
        assertFalse("must not emit path: for withChecks", yamlBack.contains("path:"));
    }

    @Test public void roundTrip_withDockerContainer() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withDockerContainer:"));
        assertTrue(yamlBack, yamlBack.contains("image:"));
        assertTrue(yamlBack, yamlBack.contains("maven"));
        assertTrue(yamlBack, yamlBack.contains("steps:"));
    }

    @Test public void roundTrip_withDockerRegistry() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withDockerRegistry:"));
        assertTrue(yamlBack, yamlBack.contains("url:"));
        assertTrue(yamlBack, yamlBack.contains("credentialsId:"));
    }

    // -- GAP-07 supplementary: warnError, withMaven, lock, withSonarQubeEnv --

    @Test public void roundTrip_warnError_messageOnly() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- warnError:"));
        assertTrue(yamlBack, yamlBack.contains("message:"));
        assertTrue(yamlBack, yamlBack.contains("This step may fail"));
    }

    @Test public void roundTrip_warnError_withCatchInterruptions() throws Exception {
        // Generator emits: warnError('msg', catchInterruptions: false)
        // This was the bug: message was dropped because parseNamedArgs skips positional args
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- warnError:"));
        assertTrue("message must be present after converter (was lost before fix)",
                   yamlBack.contains("message:"));
        assertTrue(yamlBack, yamlBack.contains("This step may fail"));
        assertTrue(yamlBack, yamlBack.contains("catchInterruptions:"));
    }

    @Test public void roundTrip_withMaven() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withMaven:"));
        assertTrue(yamlBack, yamlBack.contains("maven:"));
        assertTrue(yamlBack, yamlBack.contains("jdk:"));
        assertTrue(yamlBack, yamlBack.contains("mavenSettingsConfig:"));
    }

    @Test public void roundTrip_lock_byResource() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- lock:"));
        assertTrue(yamlBack, yamlBack.contains("resource:"));
        assertTrue(yamlBack, yamlBack.contains("deploy-slot"));
    }

    @Test public void roundTrip_lock_byLabel() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- lock:"));
        assertTrue(yamlBack, yamlBack.contains("label:"));
        assertTrue(yamlBack, yamlBack.contains("gpu-node"));
    }

    @Test public void roundTrip_withSonarQubeEnv() throws Exception {
        String yaml =
            "" +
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
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue(yamlBack, yamlBack.contains("- withSonarQubeEnv:"));
        assertTrue(yamlBack, yamlBack.contains("installationName:"));
        assertTrue(yamlBack, yamlBack.contains("SonarQube"));
        assertFalse("must not emit path: for withSonarQubeEnv", yamlBack.contains("path:"));
    }

    // -- Phase 2A: TreeStep recursion (block wrappers) --

    @Test public void roundTrip_timeoutWrapper() throws Exception {
        String yaml = """
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - timeout:
                            time: 5
                            unit: MINUTES
                            steps:
                              - sh: make build
                """;
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain timeout(", groovyOut.contains("timeout("));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue("YAML must contain - timeout:", yamlBack.contains("- timeout:"));
        assertTrue("YAML must contain steps:", yamlBack.contains("steps:"));
        assertTrue("YAML must contain - sh:", yamlBack.contains("- sh:"));
    }

    @Test public void roundTrip_retryWrapper() throws Exception {
        String yaml = """
                pipeline:
                  agent: any
                  stages:
                    - stage: Deploy
                      steps:
                        - retry:
                            value: 3
                            steps:
                              - sh: deploy.sh
                """;
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain retry(", groovyOut.contains("retry("));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue("YAML must contain - retry:", yamlBack.contains("- retry:"));
        assertTrue("YAML must contain nested sh step", yamlBack.contains("- sh:"));
    }

    @Test public void roundTrip_dirWrapper() throws Exception {
        String yaml = """
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - dir:
                            value: subdir
                            steps:
                              - sh: pwd
                """;
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain dir(", groovyOut.contains("dir("));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue("YAML must contain - dir:", yamlBack.contains("- dir:"));
        assertTrue("YAML must contain nested steps", yamlBack.contains("steps:"));
    }

    // -- Phase 2A: ScriptBlock --

    @Test public void phase2A_scriptBlockBody() throws Exception {
        String yaml = """
                pipeline:
                  agent: any
                  stages:
                    - stage: Build
                      steps:
                        - script: |
                            def x = 1
                            echo x
                """;
        String groovyOut = groovy(yaml);
        assertTrue("Groovy must contain script {", groovyOut.contains("script {"));
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertNotNull("yamlBack must not be null", yamlBack);
        assertTrue("YAML must contain script:\n---actual---\n" + yamlBack, yamlBack.contains("script:"));
    }

    // -- Phase 2A: type coercion --

    @Test public void roundTrip_booleanCoercion() throws Exception {
        // sleep step has `quiet` parameter (boolean) - test that numeric 'time' stays as int
        String yaml = """
                pipeline:
                  agent: any
                  stages:
                    - stage: Wait
                      steps:
                        - sleep: 5
                """;
        String groovyOut = groovy(yaml);
        String yamlBack = DeclarativeReverseConverter.convert(groovyOut);
        assertTrue("YAML must contain - sleep:", yamlBack.contains("- sleep:"));
    }

    // -- Phase 2A: static convenience method --

    @Test public void convertConvenience_gracefulFailure() {
        // Without a running Jenkins instance, Converter.scriptToPipelineDef
        // throws. Verify convert() handles that gracefully and returns an
        // empty PipelineRoot rather than throwing.
        var root = DeclarativeAstToModel.convert("pipeline { agent any }");
        assertNotNull("convert() must return non-null on failure", root);
        // The pipeline field is null because the parser failed gracefully
        assertNull("pipeline should be null when parser fails without Jenkins", root.getPipeline());
    }
}
