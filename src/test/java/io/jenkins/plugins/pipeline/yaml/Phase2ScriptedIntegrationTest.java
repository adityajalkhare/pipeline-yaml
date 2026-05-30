package io.jenkins.plugins.pipeline.yaml;

import io.jenkins.plugins.pipeline.yaml.converter.forward.ScriptedToGroovyConverter;
import io.jenkins.plugins.pipeline.yaml.converter.reverse.ScriptedGroovyToYamlConverter;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParseException;
import io.jenkins.plugins.pipeline.yaml.definition.YamlParser;
import io.jenkins.plugins.pipeline.yaml.model.PipelineRoot;
import io.jenkins.plugins.pipeline.yaml.model.ScriptedPipeline;
import io.jenkins.plugins.pipeline.yaml.model.ScriptedStage;
import io.jenkins.plugins.pipeline.yaml.validation.ValidationIssue;
import io.jenkins.plugins.pipeline.yaml.validation.YamlValidator;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Phase 2 integration tests: scripted pipeline YAML -> Groovy and reverse.
 */
public class Phase2ScriptedIntegrationTest {

    private final YamlParser parser = new YamlParser();
    private final ScriptedToGroovyConverter gen = new ScriptedToGroovyConverter();

    private String groovy(String yaml) throws Exception {
        return gen.generate(parser.parse(yaml));
    }

    // ========================================================================
    // Model deserialization
    // ========================================================================

    @Test
    public void scripted_basic_deserialization() throws Exception {
        String yaml = "scripted:\n  agent: docker-agent\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n";
        PipelineRoot root = parser.parse(yaml);
        assertNull("declarative pipeline should be null", root.getPipeline());
        assertNotNull("scripted should be parsed", root.getScripted());
        ScriptedPipeline scripted = root.getScripted();
        assertEquals("docker-agent", scripted.getAgent());
        assertNotNull(scripted.getStages());
        assertEquals(1, scripted.getStages().size());
        assertEquals("Build", scripted.getStages().get(0).getName());
    }

    @Test
    public void scripted_agentAny_isNull() throws Exception {
        String yaml = "scripted:\n  stages:\n    - stage: S\n      steps:\n        - sh: echo hi\n";
        PipelineRoot root = parser.parse(yaml);
        ScriptedPipeline scripted = root.getScripted();
        assertNull("agent should be null when not set", scripted.getAgent());
    }

    @Test(expected = YamlParseException.class)
    public void both_pipeline_and_scripted_fails() throws Exception {
        String yaml = "pipeline:\n  agent: any\n  stages: []\nscripted:\n  stages: []\n";
        parser.parse(yaml);
    }

    // ========================================================================
    // Groovy generation
    // ========================================================================

    @Test
    public void scripted_basic_generatesNodeBlock() throws Exception {
        String g = groovy("scripted:\n  agent: 'linux'\n  stages:\n    - stage: Build\n      steps:\n        - sh: 'mvn package'\n");
        assertContains(g, "node('linux')");
        assertContains(g, "stage('Build')");
        assertContains(g, "sh");
    }

    @Test
    public void scripted_agentAny_generatesBareNode() throws Exception {
        String g = groovy("scripted:\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n");
        assertContains(g, "node {");
        assertContains(g, "stage('S')");
    }

    @Test
    public void scripted_when_expression_generatesIfStatement() throws Exception {
        String g = groovy("scripted:\n  agent: any\n  stages:\n    - stage: Deploy\n      when:\n        expression: \"env.BRANCH_NAME == 'main'\"\n      steps:\n        - sh: kubectl apply\n");
        assertContains(g, "if (env.BRANCH_NAME == 'main')");
        assertContains(g, "stage('Deploy')");
    }

    @Test
    public void scripted_post_generates_tryCatchFinally() throws Exception {
        String g = groovy("scripted:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n  post:\n    always:\n      - sh: echo done\n    failure:\n      - sh: echo failed\n");
        assertContains(g, "try {");
        assertContains(g, "} catch (err) {");
        assertContains(g, "throw err");
        assertContains(g, "} finally {");
    }

    @Test
    public void scripted_post_success_generatesConditional() throws Exception {
        String g = groovy("scripted:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n  post:\n    success:\n      - sh: echo ok\n    always:\n      - sh: echo cleanup\n");
        assertContains(g, "if (currentBuild.result == null || currentBuild.result == 'SUCCESS')");
    }

    @Test
    public void scripted_vars_emittedAsPreamble() throws Exception {
        String g = groovy("vars:\n  APP_NAME: myapp\nscripted:\n  stages:\n    - stage: S\n      steps:\n        - sh: echo ${APP_NAME}\n");
        // vars: should appear before node block
        int varsIdx = g.indexOf("def APP_NAME");
        int nodeIdx = g.indexOf("node");
        assertTrue("vars should precede node block", varsIdx < nodeIdx);
    }

    @Test
    public void scripted_stageWithAgent_generatesNestedNodeBlock() throws Exception {
        String g = groovy("scripted:\n  agent: any\n  stages:\n    - stage: Deploy\n      agent: deploy-node\n      steps:\n        - sh: kubectl apply\n");
        assertContains(g, "node('deploy-node')");
    }

    @Test
    public void scripted_basic_fromFixture() throws Exception {
        String yaml = loadFixture("scripted/basic-scripted.yaml");
        String g = groovy(yaml);
        assertContains(g, "node('docker-agent')");
        assertContains(g, "stage('Build')");
        assertContains(g, "stage('Test')");
        assertContains(g, "if (env.BRANCH_NAME == 'main')");
        assertContains(g, "stage('Deploy')");
    }

    @Test
    public void scripted_withPost_fromFixture() throws Exception {
        String yaml = loadFixture("scripted/scripted-with-post.yaml");
        String g = groovy(yaml);
        assertContains(g, "try {");
        assertContains(g, "catch (err)");
        assertContains(g, "finally {");
    }

    @Test
    public void scripted_full_fromFixture() throws Exception {
        String yaml = loadFixture("scripted/scripted-full.yaml");
        String g = groovy(yaml);
        assertContains(g, "node('build-node')");
        assertContains(g, "stage('Checkout')");
        assertContains(g, "stage('Build')");
        assertContains(g, "stage('Push')");
        assertContains(g, "stage('Deploy')");
        assertContains(g, "node('deploy-node')");
        assertContains(g, "try {");
    }

    // ========================================================================
    // Validator tests
    // ========================================================================

    @Test
    public void validator_accepts_valid_scripted() {
        String yaml = "scripted:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hello\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        List<ValidationIssue> errors = issues.stream()
                .filter(i -> i.getSeverity() == ValidationIssue.Severity.ERROR)
                .toList();
        assertTrue("Expected no errors, got: " + errors, errors.isEmpty());
    }

    @Test
    public void validator_rejects_both_pipeline_and_scripted() {
        String yaml = "pipeline:\n  agent: any\n  stages: []\nscripted:\n  stages: []\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        assertTrue("Expected at least one error",
                issues.stream().anyMatch(i -> i.getSeverity() == ValidationIssue.Severity.ERROR));
    }

    @Test
    public void validator_rejects_scripted_without_stages() {
        String yaml = "scripted:\n  agent: any\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        assertTrue("Expected error for missing stages",
                issues.stream().anyMatch(i ->
                        i.getSeverity() == ValidationIssue.Severity.ERROR
                        && i.getMessage().contains("stages")));
    }

    @Test
    public void validator_rejects_scripted_stage_without_name() {
        String yaml = "scripted:\n  stages:\n    - steps:\n        - echo: hello\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        assertTrue("Expected error for missing stage name",
                issues.stream().anyMatch(i -> i.getSeverity() == ValidationIssue.Severity.ERROR));
    }

    @Test
    public void validator_warns_scripted_stage_without_steps() {
        String yaml = "scripted:\n  stages:\n    - stage: Empty\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        assertTrue("Expected warning for empty stage",
                issues.stream().anyMatch(i -> i.getSeverity() == ValidationIssue.Severity.WARNING));
    }

    @Test
    public void validator_rejects_unknown_scripted_key() {
        String yaml = "scripted:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n  unknownKey: foo\n";
        List<ValidationIssue> issues = new YamlValidator().validate(yaml);
        assertTrue("Expected warning for unknown scripted key",
                issues.stream().anyMatch(i -> i.getMessage().contains("unknownKey")));
    }

    // ========================================================================
    // Reverse converter: Groovy -> YAML (ScriptedGroovyToYamlConverter)
    // ========================================================================

    @Test
    public void reverseConverter_basicNode_producesScriptedYaml() {
        String groovy = "node('linux') {\n  stage('Build') {\n    sh 'mvn package'\n  }\n}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "scripted:");
        assertContains(yaml, "stage: Build");
        assertContains(yaml, "agent: linux");
    }

    @Test
    public void reverseConverter_bareNode_producesScriptedYaml() {
        String groovy = "node {\n  stage('Test') {\n    sh 'mvn test'\n  }\n}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "scripted:");
        assertContains(yaml, "stage: Test");
        // no agent label
        assertFalse("bare node should not emit agent", yaml.contains("agent: "));
    }

    @Test
    public void reverseConverter_ifWrappedStage_producesWhenExpression() {
        String groovy = "node {\n  if (env.BRANCH_NAME == 'main') {\n    stage('Deploy') {\n      sh 'kubectl apply'\n    }\n  }\n}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "stage: Deploy");
        assertContains(yaml, "when:");
        assertContains(yaml, "expression:");
    }

    @Test(expected = IllegalArgumentException.class)
    public void reverseConverter_noNodeCall_throws() {
        ScriptedGroovyToYamlConverter.parse("echo 'not a scripted pipeline'\n");
    }

    @Test
    public void reverseConverter_tryCatch_producesPost() {
        String groovy = "node {\n"
                + "  try {\n"
                + "    stage('S') { sh 'echo hi' }\n"
                + "  } catch (err) {\n"
                + "    sh 'echo failed'\n"
                + "    throw err\n"
                + "  } finally {\n"
                + "    sh 'echo always'\n"
                + "  }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "post:");
        assertContains(yaml, "failure:");
        assertContains(yaml, "always:");
    }

    // ========================================================================
    // Round-trip smoke tests: YAML -> Groovy -> (validate Groovy shape)
    // ========================================================================

    @Test
    public void roundTrip_basicScripted() throws Exception {
        String yaml = "scripted:\n  agent: runner\n  stages:\n    - stage: Go\n      steps:\n        - sh: go build ./...\n";
        String g = groovy(yaml);
        assertContains(g, "node('runner') {");
        assertContains(g, "stage('Go') {");
    }

    @Test
    public void groovyStep_flowMapping_treatedAsClosure() throws Exception {
        // When user writes `- groovy: { this.sh(echo done) }` without quoting,
        // YAML parses it as a flow mapping {key: null}. The deserializer should
        // reconstruct it as a Groovy closure string.
        String yaml = "scripted:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - groovy: { this.sh(echo done) }\n";
        String g = groovy(yaml);
        assertContains(g, "this.sh(echo done)");
    }

    @Test
    public void reverseConverter_invalidGroovy_fallsBackToLineParsing() {
        // Groovy that doesn't compile (unquoted reserved keywords), but is clearly
        // a scripted pipeline structure. The line-based fallback should extract it.
        String groovy = "node('linux') {\n"
                + "    try {\n"
                + "        stage('Build') {\n"
                + "            this.sh(mvn clean package)\n"
                + "        }\n"
                + "        if ((env.BRANCH_NAME == main)) {\n"
                + "            stage('Deploy') {\n"
                + "                this.sh(kubectl apply -f deploy.yaml)\n"
                + "            }\n"
                + "        }\n"
                + "    } catch (err) {\n"
                + "        this.sh(echo build failed)\n"
                + "        throw err\n"
                + "    } finally {\n"
                + "        this.sh(echo pipeline done)\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "scripted:");
        assertContains(yaml, "agent: linux");
        assertContains(yaml, "stage: Build");
        assertContains(yaml, "stage: Deploy");
        assertContains(yaml, "this.sh(mvn clean package)");
        assertContains(yaml, "failure:");
        assertContains(yaml, "this.sh(echo build failed)");
        assertContains(yaml, "always:");
    }

    @Test
    public void reverseConverter_wrapperMethods_descendsIntoTimeoutAndNestedNode() {
        String groovy = "node('master') {\n"
                + "    timeout(time: 1, unit: 'HOURS') {\n"
                + "        stage('Stash Workspace') {\n"
                + "            checkout scm\n"
                + "            stash includes: '**/*', name: 'workspace'\n"
                + "        }\n"
                + "        def agentLabel = params.agent\n"
                + "        stage('Get THE CASH') {\n"
                + "            node(agentLabel) {\n"
                + "                dir(buildDirectory) {\n"
                + "                    unstash 'workspace'\n"
                + "                    sh 'mvn clean test'\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "        stage('Cleanup') {\n"
                + "            node(agentLabel) {\n"
                + "                sh 'rm -rf build'\n"
                + "            }\n"
                + "            cleanWs()\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "scripted:");
        assertContains(yaml, "agent: master");
        assertContains(yaml, "stage: Stash Workspace");
        assertContains(yaml, "stage: Get THE CASH");
        assertContains(yaml, "stage: Cleanup");
    }

    // ========================================================================
    // Real-world patterns: nested nodes, init code, preamble, deep wrappers
    // ========================================================================

    @Test
    public void reverseConverter_capturesPreStageVarDefs_asInit() {
        // Pattern: variable definitions between stages (common in scripted pipelines)
        String groovy = "node('master') {\n"
                + "    timeout(time: 1, unit: 'HOURS') {\n"
                + "        stage('Setup') {\n"
                + "            checkout scm\n"
                + "        }\n"
                + "\n"
                + "        def agentLabel = params.agent\n"
                + "        def isMac = agentLabel.contains('mac')\n"
                + "        def buildDir = isMac ? '/tmp/build' : 'C:/build'\n"
                + "\n"
                + "        stage('Build') {\n"
                + "            echo 'building'\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "init:");
        assertContains(yaml, "def agentLabel = params.agent");
        assertContains(yaml, "def isMac = agentLabel.contains('mac')");
        assertContains(yaml, "stage: Setup");
        assertContains(yaml, "stage: Build");
    }

    @Test
    public void reverseConverter_capturesPreNodeCode_asPreamble() {
        // Pattern: helper functions defined before node() (utility pipelines)
        String groovy = "def merge(Map a, Map b) {\n"
                + "    def result = new LinkedHashMap(a)\n"
                + "    b.each { k, v -> result[k] = v }\n"
                + "    return result\n"
                + "}\n"
                + "\n"
                + "node('master') {\n"
                + "    stage('Run') {\n"
                + "        echo 'hello'\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "preamble:");
        assertContains(yaml, "def merge(Map a, Map b)");
        assertContains(yaml, "stage: Run");
    }

    @Test
    public void reverseConverter_nestedNodeInsideStage_preservedVerbatim() {
        // Pattern: stage spawns work on a different agent
        String groovy = "node('master') {\n"
                + "    stage('Deploy') {\n"
                + "        node('deploy-agent') {\n"
                + "            dir('/opt/deploy') {\n"
                + "                sh 'kubectl apply -f deploy.yaml'\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "stage: Deploy");
        // Now typed: node block step with nested dir and sh
        assertContains(yaml, "node:");
        assertContains(yaml, "label: deploy-agent");
        assertContains(yaml, "dir:");
        assertContains(yaml, "path: /opt/deploy");
        assertContains(yaml, "sh: kubectl apply -f deploy.yaml");
    }

    @Test
    public void reverseConverter_deepWrapperNesting_findsStages() {
        // Pattern: timestamps { ansiColor { timeout { stage() } } }
        String groovy = "node('master') {\n"
                + "    timestamps {\n"
                + "        ansiColor('xterm') {\n"
                + "            timeout(time: 30, unit: 'MINUTES') {\n"
                + "                stage('Execute') {\n"
                + "                    sh 'make test'\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "stage: Execute");
        // sh is now a typed step, and wrappers are peeled as options
        assertContains(yaml, "- sh: make test");
        assertContains(yaml, "options:");
        assertContains(yaml, "timestamps: true");
        assertContains(yaml, "ansiColor: xterm");
        assertContains(yaml, "timeout:");
    }

    @Test
    public void reverseConverter_withCredentialsInsideStage_preservedVerbatim() {
        // Pattern: credentials wrapping shell commands in a stage
        String groovy = "node('builder') {\n"
                + "    stage('Integration Test') {\n"
                + "        withCredentials([string(credentialsId: 'db-pass', variable: 'DB_PASS')]) {\n"
                + "            sh \"DB_PASSWORD=${DB_PASS} mvn verify\"\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "stage: Integration Test");
        assertContains(yaml, "withCredentials");
        assertContains(yaml, "DB_PASS");
    }

    @Test
    public void reverseConverter_earlyReturnAndDisplayName_capturedInInit() {
        // Pattern: currentBuild assignment and early-exit guard
        String groovy = "node('master') {\n"
                + "    currentBuild.displayName = \"#${currentBuild.number} - ${params.env}\"\n"
                + "    if (params.disabled) {\n"
                + "        currentBuild.result = 'NOT_BUILT'\n"
                + "        return\n"
                + "    }\n"
                + "    stage('Run') {\n"
                + "        sh './run.sh'\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "init:");
        assertContains(yaml, "currentBuild.displayName");
        assertContains(yaml, "stage: Run");
    }

    @Test
    public void reverseConverter_complexPipeline_nestedNodesAndVarDefs() {
        // Full pattern: pre-stage vars, nested node(), dir(), withCredentials(), if/else
        String groovy = "node('master') {\n"
                + "    timeout(time: 1, unit: 'HOURS') {\n"
                + "        stage('Checkout') {\n"
                + "            checkout scm\n"
                + "            stash includes: '**/*', name: 'src'\n"
                + "        }\n"
                + "\n"
                + "        def targetAgent = params.agent\n"
                + "        def isMac = targetAgent.contains('mac')\n"
                + "        def workDir = isMac ? '/tmp/workspace' : 'C:/workspace'\n"
                + "        def jdk = isMac ? '/usr/lib/jvm/java-11' : 'C:/jdk-11'\n"
                + "\n"
                + "        stage('Test') {\n"
                + "            node(targetAgent) {\n"
                + "                dir(workDir) {\n"
                + "                    unstash 'src'\n"
                + "                    withCredentials([string(credentialsId: 'api-key', variable: 'API_KEY')]) {\n"
                + "                        if (isMac) {\n"
                + "                            withEnv([\"JAVA_HOME=${jdk}\"]) {\n"
                + "                                sh 'mvn test'\n"
                + "                            }\n"
                + "                        } else {\n"
                + "                            bat \"set JAVA_HOME=${jdk} && mvn test\"\n"
                + "                        }\n"
                + "                    }\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "\n"
                + "        stage('Cleanup') {\n"
                + "            node(targetAgent) {\n"
                + "                sh \"rm -rf ${workDir} || true\"\n"
                + "            }\n"
                + "            cleanWs()\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);

        // Verify structure
        assertContains(yaml, "agent: master");
        assertContains(yaml, "stage: Checkout");
        assertContains(yaml, "stage: Test");
        assertContains(yaml, "stage: Cleanup");

        // Verify init captures variable definitions
        assertContains(yaml, "init:");
        assertContains(yaml, "def targetAgent = params.agent");
        assertContains(yaml, "def isMac = targetAgent.contains('mac')");

        // Verify nested node/dir/withCredentials extracted as typed block steps
        assertContains(yaml, "node:");
        assertContains(yaml, "label: ${targetAgent}");
        assertContains(yaml, "dir:");
        assertContains(yaml, "withCredentials");
        assertContains(yaml, "mvn test");
    }

    @Test
    public void reverseConverter_configDrivenPipeline_readYamlAndBuildJob() {
        // Pattern: read config, compute values, trigger downstream job
        String groovy = "def merge(Map a, Map b) {\n"
                + "    def result = new LinkedHashMap(a)\n"
                + "    b.each { k, v -> result[k] = v }\n"
                + "    return result\n"
                + "}\n"
                + "\n"
                + "node('master') {\n"
                + "    currentBuild.displayName = \"#${currentBuild.number} - ${params.env}\"\n"
                + "    timeout(time: 1, unit: 'HOURS') {\n"
                + "        stage('Trigger Downstream') {\n"
                + "            checkout scm\n"
                + "            def config = readYaml(file: 'config/env.yaml')\n"
                + "            def merged = merge(config.defaults, config.overrides)\n"
                + "            build job: 'downstream/job', parameters: [\n"
                + "                string(name: 'target', value: merged.target)\n"
                + "            ]\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);

        // Pre-node helper function in preamble
        assertContains(yaml, "preamble:");
        assertContains(yaml, "def merge(Map a, Map b)");

        // Pre-stage code in init
        assertContains(yaml, "init:");
        assertContains(yaml, "currentBuild.displayName");

        // Stage preserved - build with complex params (method calls) falls to groovy:
        assertContains(yaml, "stage: Trigger Downstream");
        assertContains(yaml, "readYaml");
        assertContains(yaml, "build job:");  // preserved as raw groovy source
    }

    @Test
    public void forwardConverter_emitsInitBeforeStages() throws Exception {
        String yaml = "scripted:\n"
                + "  agent: master\n"
                + "  init:\n"
                + "    - \"def x = params.value\"\n"
                + "    - \"def y = x + 1\"\n"
                + "  stages:\n"
                + "    - stage: Build\n"
                + "      steps:\n"
                + "        - sh: \"echo ${x}\"\n";
        String result = groovy(yaml);
        assertContains(result, "node('master')");
        assertContains(result, "def x = params.value");
        assertContains(result, "def y = x + 1");
        assertContains(result, "stage('Build')");
        // init must come before stages
        int initPos = result.indexOf("def x = params.value");
        int stagePos = result.indexOf("stage('Build')");
        assertTrue("init must come before stages", initPos < stagePos);
    }

    @Test
    public void forwardConverter_emitsPreambleBeforeNode() throws Exception {
        String yaml = "preamble:\n"
                + "  - |\n"
                + "    def helper(x) {\n"
                + "        return x * 2\n"
                + "    }\n"
                + "scripted:\n"
                + "  agent: master\n"
                + "  stages:\n"
                + "    - stage: Use Helper\n"
                + "      steps:\n"
                + "        - sh: \"echo done\"\n";
        String result = groovy(yaml);
        assertContains(result, "def helper(x)");
        assertContains(result, "node('master')");
        // preamble must come before node
        int preamblePos = result.indexOf("def helper(x)");
        int nodePos = result.indexOf("node('master')");
        assertTrue("preamble must come before node", preamblePos < nodePos);
    }

    // ========================================================================
    // Typed step round-trip tests
    // ========================================================================

    @Test
    public void typedSimpleSteps_roundTrip() {
        String groovy = "node('linux') {\n"
                + "    stage('Build') {\n"
                + "        checkout scm\n"
                + "        sh 'mvn clean package'\n"
                + "        echo 'Done'\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "- sh: mvn clean package");
        assertContains(yaml, "- echo: Done");
        assertContains(yaml, "- checkout: scm");
        assertNotContains(yaml, "groovy:");
    }

    @Test
    public void typedNamedArgSteps_roundTrip() {
        String groovy = "node('linux') {\n"
                + "    stage('Archive') {\n"
                + "        archiveArtifacts artifacts: '**/*.jar', fingerprint: true\n"
                + "        junit testResults: '**/surefire-reports/*.xml'\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "archiveArtifacts:");
        assertContains(yaml, "artifacts:");
        assertContains(yaml, "junit:");
    }

    @Test
    public void typedBlockSteps_roundTrip() {
        String groovy = "node('linux') {\n"
                + "    stage('Deploy') {\n"
                + "        dir('/opt/app') {\n"
                + "            sh 'make deploy'\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "dir:");
        assertContains(yaml, "path: /opt/app");
        assertContains(yaml, "sh: make deploy");
        assertNotContains(yaml, "groovy:");
    }

    @Test
    public void mixedTypedAndGroovy_roundTrip() {
        String groovy = "node('linux') {\n"
                + "    stage('Build') {\n"
                + "        def x = someHelper()\n"
                + "        sh 'mvn package'\n"
                + "        echo 'done'\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        // sh and echo typed, def x = ... is groovy fallback
        assertContains(yaml, "- sh: mvn package");
        assertContains(yaml, "- echo: done");
        assertContains(yaml, "groovy:");
        assertContains(yaml, "someHelper");
    }

    @Test
    public void topLevelTimeout_becomesOption() {
        String groovy = "node('linux') {\n"
                + "    timeout(time: 30, unit: 'MINUTES') {\n"
                + "        stage('Build') {\n"
                + "            sh 'make'\n"
                + "        }\n"
                + "        stage('Test') {\n"
                + "            sh 'make test'\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "options:");
        assertContains(yaml, "timeout:");
        assertContains(yaml, "time: 30");
        assertNotContains(yaml, "groovy: timeout");
    }

    @Test
    public void nestedOptions_preserveOrder() {
        String groovy = "node('linux') {\n"
                + "    timeout(time: 30, unit: 'MINUTES') {\n"
                + "        timestamps {\n"
                + "            retry(2) {\n"
                + "                stage('Build') {\n"
                + "                    sh 'make'\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "options:");
        // Order: timeout, timestamps, retry (outside-in)
        int timeoutPos = yaml.indexOf("timeout:");
        int timestampsPos = yaml.indexOf("timestamps:");
        int retryPos = yaml.indexOf("retry:");
        assertTrue("timeout before timestamps", timeoutPos < timestampsPos);
        assertTrue("timestamps before retry", timestampsPos < retryPos);
    }

    @Test
    public void optionInsideStage_becomesBlockStep() {
        String groovy = "node('linux') {\n"
                + "    stage('Build') {\n"
                + "        timeout(time: 5, unit: 'MINUTES') {\n"
                + "            sh 'make build'\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        // timeout inside stage is a block step, NOT a top-level option
        assertNotContains(yaml, "options:");
        assertContains(yaml, "timeout:");
        assertContains(yaml, "time: 5");
        assertContains(yaml, "sh: make build");
    }

    @Test
    public void noArgSteps_emitAsTrue() {
        String groovy = "node('linux') {\n"
                + "    stage('Cleanup') {\n"
                + "        deleteDir()\n"
                + "        cleanWs()\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        assertContains(yaml, "deleteDir: true");
        assertContains(yaml, "cleanWs: true");
    }

    @Test
    public void optionWrappingStageWithInitSiblings_becomesOption() {
        String groovy = "node('master') {\n"
                + "    currentBuild.displayName = \"#${currentBuild.number}\"\n"
                + "    timeout(time: 1, unit: 'HOURS') {\n"
                + "        stage('Deploy') {\n"
                + "            sh 'deploy.sh'\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        String yaml = ScriptedGroovyToYamlConverter.parse(groovy);
        // timeout wraps the stage from outside; should be captured as a pipeline option
        assertContains(yaml, "options:");
        assertContains(yaml, "timeout:");
        assertContains(yaml, "time: 1");
        assertContains(yaml, "unit: HOURS");
        assertContains(yaml, "init:");
        assertContains(yaml, "stage: Deploy");
        assertContains(yaml, "sh: deploy.sh");
    }

    @Test
    public void forwardConverter_emitsOptions() throws Exception {
        String yaml = "scripted:\n"
                + "  agent: linux\n"
                + "  options:\n"
                + "    - timeout:\n"
                + "        time: 30\n"
                + "        unit: MINUTES\n"
                + "    - timestamps: true\n"
                + "  stages:\n"
                + "    - stage: Build\n"
                + "      steps:\n"
                + "        - sh: make\n";
        String result = groovy(yaml);
        assertContains(result, "timeout(time: 30, unit: 'MINUTES')");
        assertContains(result, "timestamps {");
        assertContains(result, "stage('Build')");
    }

    // ========================================================================
    // Helper methods
    // ========================================================================

    private static void assertNotContains(String actual, String unexpected) {
        assertFalse("Should NOT contain: " + unexpected + "\nActual:\n" + actual,
                actual.contains(unexpected));
    }

    private static void assertContains(String actual, String expected) {
        assertTrue("Expected to contain: " + expected + "\nActual:\n" + actual,
                actual.contains(expected));
    }

    private static String loadFixture(String name) throws Exception {
        var url = Phase2ScriptedIntegrationTest.class.getResource("/pipelines/" + name);
        assertNotNull("Fixture not found: " + name, url);
        return Files.readString(Path.of(url.toURI()), StandardCharsets.UTF_8);
    }
}
