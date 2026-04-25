package io.jenkins.plugins.pipeline_as_yaml_ng;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import io.jenkins.plugins.pipeline_as_yaml_ng.template.RemoteTemplateLoader;
import io.jenkins.plugins.pipeline_as_yaml_ng.template.TemplateResolver;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.IncludeResolver;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParseException;
import io.jenkins.plugins.pipeline_as_yaml_ng.ui.JsonSchemaGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.ValidationIssue;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.YamlValidator;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Phase 1 integration tests: comprehensive coverage for plan steps 8-23.
 * Focuses on agent types, when conditions, post conditions, options, matrix,
 * wrapper steps, control flow edge cases, templates, validators, and dry-run.
 *
 * Renamed from Phase2ComprehensiveTest - these test Phase 1 (Full Declarative)
 * features, NOT Phase 2 (Scripted Pipeline) from the plan.
 */
public class Phase1IntegrationTest {

    private final YamlParser parser = new YamlParser();
    private final GroovyGenerator gen = new GroovyGenerator();

    private String groovy(String yaml) throws Exception {
        return gen.generate(parser.parse(yaml));
    }

    // ========================================================================
    // Step 8: ALL AGENT TYPES
    // ========================================================================

    @Test public void agentDocker_basic() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent:\n    docker:\n      image: maven:3.8\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("agent {"));
        assertTrue(g, g.contains("docker"));
        assertTrue(g, g.contains("maven:3.8"));
    }

    @Test public void agentDocker_withArgs() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent:\n    docker:\n      image: node:18\n      args: '-v /tmp:/tmp'\n      registryUrl: 'https://registry.example.com'\n      registryCredentialsId: docker-creds\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("node:18"));
        assertTrue(g, g.contains("args"));
    }

    @Test public void agentDockerfile() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent:\n    dockerfile:\n      filename: Dockerfile.ci\n      dir: docker/\n      label: linux\n      additionalBuildArgs: '--build-arg VERSION=1.0'\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("dockerfile"));
        assertTrue(g, g.contains("Dockerfile.ci"));
    }

    @Test public void agentNode_withCustomWorkspace() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent:\n    node:\n      label: linux\n      customWorkspace: /opt/build\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("node"));
        assertTrue(g, g.contains("label 'linux'") || g.contains("label: 'linux'"));
    }

    @Test public void agentKubernetes_full() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent:\n    kubernetes:\n      yaml: |\n        apiVersion: v1\n        kind: Pod\n      defaultContainer: jnlp\n      inheritFrom: base-agent\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("kubernetes"));
        assertTrue(g, g.contains("defaultContainer") || g.contains("jnlp"));
    }

    // ========================================================================
    // Step 8: WHEN CONDITIONS
    // ========================================================================

    @Test public void when_branch_withComparator() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        branch: 'release/*'\n      steps:\n        - echo: deploying\n");
        assertTrue(g, g.contains("when"));
        assertTrue(g, g.contains("branch"));
    }

    @Test public void when_expression() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        expression: \"env.BRANCH_NAME == 'main'\"\n      steps:\n        - echo: deploying\n");
        assertTrue(g, g.contains("expression"));
    }

    @Test public void when_tag() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        tag: 'v*'\n      steps:\n        - echo: release\n");
        assertTrue(g, g.contains("tag"));
    }

    @Test public void when_buildingTag() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        buildingTag: true\n      steps:\n        - echo: tagged\n");
        assertTrue(g, g.contains("buildingTag"));
    }

    @Test public void when_environment() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        environment:\n          name: DEPLOY\n          value: 'true'\n      steps:\n        - echo: deploying\n");
        assertTrue(g, g.contains("environment"));
    }

    @Test public void when_changelog() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        changelog: '.*\\\\[ci skip\\\\].*'\n      steps:\n        - echo: skipping\n");
        assertTrue(g, g.contains("changelog"));
    }

    @Test public void when_changeset() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        changeset: 'src/**'\n      steps:\n        - echo: building\n");
        assertTrue(g, g.contains("changeset"));
    }

    @Test public void when_not() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        not:\n          branch: main\n      steps:\n        - echo: not main\n");
        assertTrue(g, g.contains("not"));
    }

    @Test public void when_allOf() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        allOf:\n          - branch: main\n          - environment:\n              name: DEPLOY\n              value: 'true'\n      steps:\n        - echo: deploy main\n");
        assertTrue(g, g.contains("allOf"));
    }

    @Test public void when_anyOf() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        anyOf:\n          - branch: main\n          - branch: develop\n      steps:\n        - echo: important branch\n");
        assertTrue(g, g.contains("anyOf"));
    }

    @Test public void when_triggeredBy() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        triggeredBy: 'SCMTrigger'\n      steps:\n        - echo: scm triggered\n");
        assertTrue(g, g.contains("triggeredBy"));
    }

    @Test public void when_equals() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        equals:\n          expected: 'SUCCESS'\n          actual: \"${currentBuild.result}\"\n      steps:\n        - echo: success\n");
        assertTrue(g, g.contains("equals"));
    }

    @Test public void when_changeRequest() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        changeRequest: main\n      steps:\n        - echo: PR to main\n");
        assertTrue(g, g.contains("changeRequest"));
    }

    @Test public void when_beforeAgent() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        beforeAgent: true\n        branch: main\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("beforeAgent true"));
    }

    @Test public void when_beforeInput() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      when:\n        beforeInput: true\n        branch: main\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("beforeInput true"));
    }

    // ========================================================================
    // Step 8: POST CONDITIONS
    // ========================================================================

    @Test public void post_allConditions() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n  post:\n    always:\n      - echo: always\n    success:\n      - echo: success\n    failure:\n      - echo: failure\n    unstable:\n      - echo: unstable\n    changed:\n      - echo: changed\n    fixed:\n      - echo: fixed\n    regression:\n      - echo: regression\n    aborted:\n      - echo: aborted\n    cleanup:\n      - echo: cleanup\n");
        assertTrue(g, g.contains("post {"));
        assertTrue(g, g.contains("always {"));
        assertTrue(g, g.contains("success {"));
        assertTrue(g, g.contains("failure {"));
        assertTrue(g, g.contains("cleanup {"));
    }

    // ========================================================================
    // Step 8: OPTIONS
    // ========================================================================

    @Test public void options_timeout() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - timeout:\n        time: 1\n        unit: HOURS\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("options {"));
        assertTrue(g, g.contains("timeout("));
    }

    @Test public void options_skipDefaultCheckout() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - skipDefaultCheckout: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("skipDefaultCheckout"));
    }

    @Test public void options_timestamps() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - timestamps: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("timestamps"));
    }

    @Test public void options_retry() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - retry: 3\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("retry(3)"));
    }

    @Test public void options_disableConcurrentBuilds() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - disableConcurrentBuilds: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("disableConcurrentBuilds"));
    }

    // ========================================================================
    // Step 8: PARAMETERS
    // ========================================================================

    @Test public void parameters_allTypes() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  parameters:\n    - string:\n        name: NAME\n        defaultValue: World\n        description: Name to greet\n    - booleanParam:\n        name: DEBUG\n        defaultValue: false\n    - choice:\n        name: ENV\n        choices:\n          - dev\n          - staging\n          - prod\n    - text:\n        name: CONFIG\n        defaultValue: '{}'\n    - password:\n        name: SECRET\n        defaultValue: s3cret\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("parameters {"));
        assertTrue(g, g.contains("string("));
        assertTrue(g, g.contains("booleanParam("));
        assertTrue(g, g.contains("choice("));
        assertTrue(g, g.contains("text("));
        assertTrue(g, g.contains("password("));
    }

    // ========================================================================
    // Step 8: TRIGGERS
    // ========================================================================

    @Test public void triggers_cron() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - cron: 'H/15 * * * *'\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("triggers {"));
        assertTrue(g, g.contains("cron("));
    }

    @Test public void triggers_pollSCM() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - pollSCM: 'H * * * *'\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("pollSCM("));
    }

    // ========================================================================
    // Step 8: MATRIX
    // ========================================================================

    @Test public void matrix_basic() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Matrix Build\n      matrix:\n        axes:\n          - axis:\n              name: PLATFORM\n              values:\n                - linux\n                - windows\n          - axis:\n              name: JDK\n              values:\n                - '11'\n                - '17'\n        stages:\n          - stage: Build\n            steps:\n              - echo: \"${PLATFORM} ${JDK}\"\n");
        assertTrue(g, g.contains("matrix {"));
        assertTrue(g, g.contains("axes {"));
        assertTrue(g, g.contains("axis {"));
    }

    @Test public void matrix_withExcludes() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Matrix\n      matrix:\n        axes:\n          - axis:\n              name: OS\n              values:\n                - linux\n                - windows\n          - axis:\n              name: JDK\n              values:\n                - '11'\n                - '17'\n        excludes:\n          - exclude:\n              - axis:\n                  name: OS\n                  values:\n                    - windows\n              - axis:\n                  name: JDK\n                  values:\n                    - '17'\n        stages:\n          - stage: Build\n            steps:\n              - echo: building\n");
        assertTrue(g, g.contains("exclude"));
    }

    // ========================================================================
    // Step 8: ENVIRONMENT
    // ========================================================================

    @Test public void environment_withCredentials() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  environment:\n    CC: gcc\n    DOCKER_CREDS:\n      credentials: docker-hub-creds\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("environment {"));
        assertTrue(g, g.contains("CC = 'gcc'"));
        assertTrue(g, g.contains("credentials("));
    }

    // ========================================================================
    // Step 8: INPUT DIRECTIVE
    // ========================================================================

    @Test public void input_basic() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      input:\n        message: \"Deploy to production?\"\n        ok: \"Deploy\"\n        submitter: admin\n      steps:\n        - echo: deploying\n");
        assertTrue(g, g.contains("input {"));
        assertTrue(g, g.contains("message"));
    }

    // ========================================================================
    // Step 8: TOOLS
    // ========================================================================

    @Test public void tools_mavenAndJDK() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  tools:\n    - maven: M3\n    - jdk: JDK17\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("tools {"));
        assertTrue(g, g.contains("maven 'M3'"));
        assertTrue(g, g.contains("jdk 'JDK17'"));
    }

    // ========================================================================
    // Step 10: MORE TYPED STEPS - wrappers
    // ========================================================================

    @Test public void configFileProviderStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - configFileProvider:\n            managedFiles:\n              - fileId: settings-xml\n                variable: MAVEN_SETTINGS\n            steps:\n              - sh: mvn -s $MAVEN_SETTINGS deploy\n");
        assertTrue(g, g.contains("configFileProvider("));
    }

    @Test public void withCredentials_certificate() throws Exception {
        // GAP-04: certificate binding type was falling through to string() default
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withCredentials:\n            bindings:\n              - certificate:\n                  credentialsId: my-cert\n                  keystoreVariable: KEYSTORE\n                  aliasVariable: ALIAS\n                  passwordVariable: PASSWORD\n            steps:\n              - sh: use-cert.sh\n");
        assertTrue(g, g.contains("certificate(credentialsId: 'my-cert'"));
        assertTrue(g, g.contains("keystoreVariable: 'KEYSTORE'"));
        assertTrue(g, g.contains("aliasVariable: 'ALIAS'"));
        assertTrue(g, g.contains("passwordVariable: 'PASSWORD'"));
        assertFalse("Must not fall through to string()", g.contains("string(variable:"));
    }

    @Test public void withCredentials_usernameColonPassword() throws Exception {
        // GAP-04: usernameColonPassword binding type was falling through to string() default
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withCredentials:\n            bindings:\n              - usernameColonPassword:\n                  credentialsId: my-creds\n                  variable: USER_PASS\n            steps:\n              - sh: curl-with-creds.sh\n");
        assertTrue(g, g.contains("usernameColonPassword(credentialsId: 'my-creds', variable: 'USER_PASS')"));
        assertFalse("Must not fall through to string()", g.contains("string(variable:"));
    }

    @Test public void withDockerRegistryStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withDockerRegistry:\n            url: https://registry.example.com\n            credentialsId: docker-creds\n            steps:\n              - sh: docker push myimage\n");
        assertTrue(g, g.contains("docker") || g.contains("withDockerRegistry"));
    }

    @Test public void podTemplateStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - podTemplate:\n            label: mypod\n            containers:\n              - name: golang\n                image: golang:1.21\n            steps:\n              - echo: in pod\n");
        assertTrue(g, g.contains("podTemplate("));
    }

    @Test public void recordCoverageStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - recordCoverage:\n            tools:\n              - name: jacoco\n");
        assertTrue(g, g.contains("recordCoverage("));
    }

    @Test public void recordIssuesStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - recordIssues:\n            tools:\n              - name: java\n            qualityGates:\n              - threshold: 1\n");
        assertTrue(g, g.contains("recordIssues("));
    }

    // ========================================================================
    // Step 10: BUILD AND COPY STEPS
    // ========================================================================

    @Test public void buildStep_downstream() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - build:\n            job: downstream-job\n            wait: true\n            propagate: false\n");
        assertTrue(g, g.contains("build(job: 'downstream-job'"));
    }

    @Test public void buildStep_withParameters() throws Exception {
        // GAP-03: parameters map should emit type(name: 'x', value: 'y') not Java Map.toString()
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - build:\n            job: downstream-job\n            parameters:\n              - string:\n                  name: VERSION\n                  value: \"1.0\"\n              - booleanParam:\n                  name: SKIP_TESTS\n                  value: false\n");
        assertTrue(g, g.contains("parameters: ["));
        assertTrue(g, g.contains("string(name: 'VERSION', value: '1.0')"));
        assertTrue(g, g.contains("booleanParam(name: 'SKIP_TESTS', value: false)"));
        assertFalse("Must not contain Java Map.toString braces", g.contains("{name="));
    }

    @Test public void buildStep_withQuietPeriod() throws Exception {
        // GAP-02: quietPeriod was silently dropped from the generated build() call
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - build:\n            job: downstream-job\n            quietPeriod: 30\n            wait: false\n");
        assertTrue(g, g.contains("quietPeriod: 30"));
        assertTrue(g, g.contains("build(job: 'downstream-job'"));
    }

    @Test public void copyArtifactsStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - copyArtifacts:\n            projectName: upstream\n            filter: '**/*.jar'\n");
        assertTrue(g, g.contains("copyArtifacts("));
    }

    // ========================================================================
    // Step 11: CONTROL FLOW EDGE CASES
    // ========================================================================

    @Test public void nestedIf() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - if:\n            condition: \"a > 0\"\n            steps:\n              - if:\n                  condition: \"b > 0\"\n                  steps:\n                    - echo: both positive\n");
        // Two if blocks should both appear
        int count = g.split("if \\(").length - 1;
        assertTrue("Expected 2 if blocks, got " + count, count >= 2);
    }

    @Test public void eachStep_inSteps() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Dynamic\n      steps:\n        - each:\n            items: \"['a', 'b', 'c']\"\n            as: item\n            steps:\n              - echo: building\n");
        assertTrue(g, g.contains("['a', 'b', 'c'].each { item ->"));
    }

    @Test public void eachStep_atStageLevel() throws Exception {
        // each: at stage level wraps stages in a .each {} loop
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - each:\n        items: \"['api', 'web']\"\n        as: svc\n      stages:\n        - stage: \"Deploy ${svc}\"\n          steps:\n            - sh: \"deploy.sh ${svc}\"\n");
        assertTrue(g, g.contains("['api', 'web'].each { svc ->"));
        assertTrue(g, g.contains("stage(\"Deploy ${svc}\")"));
    }

    @Test public void tryCatch_withVariable() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - try:\n            steps:\n              - sh: risky\n            catch:\n              variable: e\n              steps:\n                - echo: \"caught ${e}\"\n");
        assertTrue(g, g.contains("catch (e)") || g.contains("catch(e)"));
    }

    @Test public void tryCatch_withExceptionType() throws Exception {
        // When catch specifies a type, the Groovy output should be: } catch (IOException e) {
        String yaml =
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n" +
            "        - try:\n" +
            "            steps:\n" +
            "              - sh: risky\n" +
            "            catch:\n" +
            "              type: IOException\n" +
            "              variable: e\n" +
            "              steps:\n" +
            "                - echo: caught\n";
        String g = groovy(yaml);
        assertTrue(g, g.contains("} catch (IOException e) {"));
    }

    @Test public void switchStep_withDefault() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - switch:\n            on: env.BRANCH_NAME\n            cases:\n              - case: main\n                steps:\n                  - sh: deploy-prod\n              - case: develop\n                steps:\n                  - sh: deploy-dev\n            default:\n              - echo: skip\n");
        assertTrue(g, g.contains("switch (env.BRANCH_NAME)"));
        assertTrue(g, g.contains("case 'main':"));
        assertTrue(g, g.contains("case 'develop':"));
        assertTrue(g, g.contains("default:"));
    }

    @Test public void switchStep_fallThrough() throws Exception {
        // A case with no steps is a fall-through label; should NOT emit 'break' after it.
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - switch:\n            on: params.ENV\n            cases:\n              - case: staging\n              - case: preprod\n                steps:\n                  - sh: deploy-staging.sh\n            default:\n              - sh: deploy-dev.sh\n";
        String g = groovy(yaml);
        assertTrue(g, g.contains("case 'staging':"));
        assertTrue(g, g.contains("case 'preprod':"));
        assertTrue(g, g.contains("deploy-staging.sh"));
        // 'staging' is a fall-through label - there must be no 'break' between staging: and preprod:
        int stagingIdx = g.indexOf("case 'staging':");
        int preprodIdx = g.indexOf("case 'preprod':");
        String between = g.substring(stagingIdx + "case 'staging':".length(), preprodIdx);
        assertFalse("break should not appear between fall-through labels: " + between,
                between.contains("break"));
    }

    @Test public void switchStep_terminatorContinue() throws Exception {
        // terminator: continue on a case must emit 'continue' instead of 'break' in Groovy.
        String yaml =
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n" +
            "        - switch:\n            on: params.ENV\n            cases:\n" +
            "              - case: prod\n                steps:\n                  - sh: deploy-prod.sh\n                terminator: continue\n" +
            "              - case: dev\n                steps:\n                  - sh: deploy-dev.sh\n";
        String g = groovy(yaml);
        assertTrue(g, g.contains("case 'prod':"));
        assertTrue(g, g.contains("deploy-prod.sh"));
        assertTrue(g, g.contains("case 'dev':"));
        assertTrue(g, g.contains("deploy-dev.sh"));
        // prod case must use continue, not break
        int prodIdx = g.indexOf("case 'prod':");
        int devIdx  = g.indexOf("case 'dev':");
        String prodSection = g.substring(prodIdx, devIdx);
        assertTrue("prod must emit continue: " + prodSection, prodSection.contains("continue"));
        assertFalse("prod must not emit break: " + prodSection, prodSection.contains("break"));
        // dev case must use break (default)
        String devSection = g.substring(devIdx);
        assertTrue("dev must emit break: " + devSection, devSection.contains("break"));
        assertFalse("dev must not emit continue: " + devSection, devSection.contains("continue"));
    }

    @Test public void switchStep_fallThroughAndTerminatorContinue() throws Exception {
        // Fall-through label (no steps) + last case uses terminator: continue.
        String yaml =
            "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n" +
            "        - switch:\n            on: params.ENV\n            cases:\n" +
            "              - case: staging\n" +  // fall-through, no steps
            "              - case: preprod\n                steps:\n                  - sh: deploy-staging.sh\n                terminator: continue\n" +
            "            default:\n              - sh: deploy-dev.sh\n";
        String g = groovy(yaml);
        // staging is a fall-through label: case 'staging': immediately followed by case 'preprod':
        int stagingIdx  = g.indexOf("case 'staging':");
        int preprodIdx  = g.indexOf("case 'preprod':");
        assertTrue("staging must precede preprod", stagingIdx < preprodIdx);
        String between = g.substring(stagingIdx + "case 'staging':".length(), preprodIdx).trim();
        assertFalse("no break/continue between staging and preprod: " + between,
                between.contains("break") || between.contains("continue"));
        // preprod uses continue
        int defaultIdx = g.indexOf("default:");
        String preprodSection = g.substring(preprodIdx, defaultIdx);
        assertTrue("preprod must emit continue", preprodSection.contains("continue"));
        assertFalse("preprod must not emit break", preprodSection.contains("break"));
    }

    @Test public void whileStep_roundTrip() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - while:\n            condition: \"count < 5\"\n            steps:\n              - echo: loop\n");
        assertTrue(g, g.contains("while (count < 5)"));
    }

    // ========================================================================
    // Step 13: PROPERTIES PREAMBLE
    // ========================================================================

    @Test public void propertiesPreamble_multipleEntries() throws Exception {
        String g = groovy("schemaVersion: 1\nproperties:\n  - disableConcurrentBuilds: {}\n  - buildDiscarder:\n      logRotator:\n        numToKeepStr: '5'\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("properties(["));
        assertTrue(g, g.contains("disableConcurrentBuilds()"));
        assertTrue(g, g.contains("buildDiscarder("));
    }

    // ========================================================================
    // Step 14: SHARED LIBRARIES
    // ========================================================================

    @Test public void library_dynamicStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - library:\n            identifier: my-shared-lib@main\n");
        assertTrue(g, g.contains("library(identifier: 'my-shared-lib@main'"));
    }

    // ========================================================================
    // Step 15: HELPERS
    // ========================================================================

    @Test public void helpers_multipleWithMixedAnnotations() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  helpers:\n    - name: parseJson\n      nonCPS: true\n      body: \"return new groovy.json.JsonSlurper().parseText(text)\"\n      params:\n        - name: text\n          type: String\n    - name: greet\n      body: \"echo 'hello'\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("@NonCPS"));
        assertTrue(g, g.contains("def parseJson(String text)"));
        assertTrue(g, g.contains("def greet()"));
    }

    // ========================================================================
    // Step 16: VARS AND COMMANDS
    // ========================================================================

    @Test public void vars_listValue() throws Exception {
        String g = groovy("schemaVersion: 1\nvars:\n  MODULES:\n    - api\n    - web\n    - worker\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def MODULES ="));
    }

    @Test public void commands_withInputs() throws Exception {
        String g = groovy("schemaVersion: 1\ncommands:\n  - name: deployService\n    steps:\n      - sh: deploy service\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def deployService"));
    }

    // ========================================================================
    // Step 17: !INCLUDE
    // ========================================================================

    @Test public void include_basic_substitution() throws Exception {
        Path tmpDir = Files.createTempDirectory("include-test-basic");
        try {
            Path envFile = tmpDir.resolve("env.yaml");
            Files.writeString(envFile, "FOO: bar\nBAZ: qux\n", StandardCharsets.UTF_8);
            String content = "environment: !include env.yaml\npipeline: true\n";
            String resolved = IncludeResolver.resolve(content, tmpDir.toFile());
            assertTrue(resolved, resolved.contains("FOO: bar") || resolved.contains("FOO"));
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void include_maxDepth_exceeded() throws Exception {
        Path tmpDir = Files.createTempDirectory("include-depth-test");
        try {
            // Create a chain of includes 12 levels deep (exceeds MAX_DEPTH=10)
            for (int i = 0; i < 12; i++) {
                Path f = tmpDir.resolve("level" + i + ".yaml");
                if (i == 11) {
                    Files.writeString(f, "done: true\n", StandardCharsets.UTF_8);
                } else {
                    Files.writeString(f, "data: !include level" + (i + 1) + ".yaml\n", StandardCharsets.UTF_8);
                }
            }
            String content = Files.readString(tmpDir.resolve("level0.yaml"), StandardCharsets.UTF_8);
            try {
                IncludeResolver.resolve(content, tmpDir.toFile());
                fail("Expected depth limit exception");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("depth"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    // ========================================================================
    // Steps 18/19: TEMPLATE SYSTEM
    // ========================================================================

    @Test public void template_chainedExtends() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-chain");
        try {
            // base.yaml
            Path base = tmpDir.resolve("base.yaml");
            Files.writeString(base,
                    "inputs:\n  - name: greeting\n    default: hello\n" +
                    "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: ${{ inputs.greeting }}\n",
                    StandardCharsets.UTF_8);
            // mid.yaml extends base.yaml
            Path mid = tmpDir.resolve("mid.yaml");
            Files.writeString(mid,
                    "extends:\n  template: base.yaml\n  inputs:\n    greeting: bonjour\n",
                    StandardCharsets.UTF_8);
            // final extends mid
            String yaml = "extends:\n  template: mid.yaml\n";
            String resolved = TemplateResolver.resolve(yaml, tmpDir.toFile());
            assertTrue(resolved, resolved.contains("bonjour"));
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void template_circularRefDetection() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-circular");
        try {
            Path a = tmpDir.resolve("a.yaml");
            Path b = tmpDir.resolve("b.yaml");
            Files.writeString(a, "extends:\n  template: b.yaml\n", StandardCharsets.UTF_8);
            Files.writeString(b, "extends:\n  template: a.yaml\n", StandardCharsets.UTF_8);
            try {
                TemplateResolver.resolve(Files.readString(a, StandardCharsets.UTF_8), tmpDir.toFile());
                fail("Expected circular reference error");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().toLowerCase().contains("circular"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void template_missingRequiredInput() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-missing");
        try {
            Path tpl = tmpDir.resolve("tpl.yaml");
            Files.writeString(tpl,
                    "inputs:\n  - name: required_val\n    required: true\nschemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: ${{ inputs.required_val }}\n",
                    StandardCharsets.UTF_8);
            String yaml = "extends:\n  template: tpl.yaml\n  inputs: {}\n";
            try {
                TemplateResolver.resolve(yaml, tmpDir.toFile());
                fail("Expected missing required input error");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("required_val"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    // ========================================================================
    // Steps 18/19: REMOTE TEMPLATE LOADING
    // ========================================================================

    @Test public void remoteTemplateLoader_urlValidation_rejectsShellInjection() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("alias", Map.of("repositories",
                    List.of(Map.of("repository", "alias", "name", "https://evil.com/repo.git; rm -rf /", "ref", "main"))));
            fail("Expected rejection of shell metacharacters");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("disallowed"));
        }
    }

    @Test public void remoteTemplateLoader_urlValidation_rejectsBadProtocol() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("alias", Map.of("repositories",
                    List.of(Map.of("repository", "alias", "name", "file:///etc/passwd", "ref", "main"))));
            fail("Expected rejection of file:// protocol");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("protocol"));
        }
    }

    @Test public void remoteTemplateLoader_missingAlias_throws() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("nonexistent", Map.of("repositories", List.of()));
            fail("Expected alias not found");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("nonexistent"));
        }
    }

    @Test public void remoteTemplateLoader_noRepositoriesBlock_throws() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("alias", Map.of());
            fail("Expected no repositories block error");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("repositories"));
        }
    }

    @Test public void remoteTemplateLoader_nullResources_throws() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("alias", null);
            fail("Expected null resources error");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("repositories"));
        }
    }

    @Test public void remoteTemplateLoader_missingUrl_throws() {
        RemoteTemplateLoader loader = new RemoteTemplateLoader();
        try {
            loader.resolve("alias", Map.of("repositories",
                    List.of(Map.of("repository", "alias", "ref", "main"))));
            fail("Expected missing URL error");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("name") || e.getMessage().contains("url"));
        }
    }

    // ========================================================================
    // Step 21: VALIDATOR COMPREHENSIVE
    // ========================================================================

    @Test public void validator_stageWithoutName_error() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("stage")));
    }

    @Test public void validator_unknownRootKey_warning() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\nfoo: bar\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getSeverity() == ValidationIssue.Severity.WARNING));
    }

    @Test public void validator_complexPipeline_noErrors() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    timeout:\n      time: 1\n      unit: HOURS\n" +
                "  environment:\n    FOO: bar\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n" +
                "    - stage: Test\n      steps:\n        - sh: mvn test\n  post:\n    always:\n      - echo: done\n");
        long errorCount = issues.stream().filter(ValidationIssue::isError).count();
        assertEquals(0, errorCount);
    }

    @Test public void validator_lineNumber_schemaVersion() {
        int line = YamlValidator.lineOf("# comment\nschemaVersion: 1\npipeline:\n", "schemaVersion");
        assertEquals(2, line);
    }

    @Test public void validator_lineNumber_pipeline() {
        int line = YamlValidator.lineOf("schemaVersion: 1\nvars:\n  X: 1\npipeline:\n  agent: any\n", "pipeline");
        assertEquals(4, line);
    }

    // ========================================================================
    // Step 23: JSON Schema
    // ========================================================================

    @Test public void jsonSchema_isValidJson() throws Exception {
        String schema = JsonSchemaGenerator.generate();
        assertNotNull(schema);
        // Basic JSON validation: starts with { and ends with }
        assertTrue("Schema should start with {", schema.trim().startsWith("{"));
        assertTrue("Schema should end with }", schema.trim().endsWith("}"));
    }

    @Test public void jsonSchema_containsKeyElements() throws Exception {
        String schema = JsonSchemaGenerator.generate();
        assertTrue(schema.contains("schemaVersion"));
        assertTrue(schema.contains("pipeline"));
        assertTrue(schema.contains("agent"));
        assertTrue(schema.contains("stages"));
        assertTrue(schema.contains("steps"));
    }

    @Test public void jsonSchema_containsStepDefinitions() throws Exception {
        String schema = JsonSchemaGenerator.generate();
        assertTrue(schema, schema.contains("steps"));
        assertTrue(schema, schema.contains("stage"));
    }

    // ========================================================================
    // Step 12: STEP REGISTRY - additional tests
    // ========================================================================

    @Test public void stepRegistry_coerce_integerEdgeCases() {
        assertEquals(0, io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("0", "int"));
        assertEquals(-1, io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("-1", "int"));
        assertEquals(Integer.MAX_VALUE, io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce(String.valueOf(Integer.MAX_VALUE), "int"));
    }

    @Test public void stepRegistry_coerce_booleanVariants() {
        assertTrue((Boolean) io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("TRUE", "boolean"));
        assertTrue((Boolean) io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("Yes", "boolean"));
        assertFalse((Boolean) io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("false", "boolean"));
        assertFalse((Boolean) io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry.coerce("NO", "boolean"));
    }

    // ========================================================================
    // Step 10: GENERIC STEP PASSTHROUGH
    // ========================================================================

    @Test public void genericStep_unknownStepPassthrough() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - myCustomStep:\n            param1: value1\n            param2: 42\n");
        assertTrue(g, g.contains("myCustomStep("));
    }

    @Test public void genericStep_scalarArg() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - someStep: hello\n");
        assertTrue(g, g.contains("someStep 'hello'"));
    }

    // ========================================================================
    // ROUND-TRIP: production-like YAML
    // ========================================================================

    @Test public void fullPipeline_multiStageWithPost() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  environment:\n" +
                "    APP: myapp\n" +
                "  stages:\n" +
                "    - stage: Build\n" +
                "      steps:\n" +
                "        - sh: mvn clean package\n" +
                "    - stage: Test\n" +
                "      steps:\n" +
                "        - sh: mvn verify\n" +
                "        - junit:\n" +
                "            testResults: '**/target/surefire-reports/*.xml'\n" +
                "    - stage: Deploy\n" +
                "      when:\n" +
                "        branch: main\n" +
                "      steps:\n" +
                "        - sh: ./deploy.sh\n" +
                "  post:\n" +
                "    always:\n" +
                "      - echo: Pipeline complete\n" +
                "    failure:\n" +
                "      - echo: Build failed\n");
        assertTrue(g, g.contains("pipeline {"));
        assertTrue(g, g.contains("stage('Build')"));
        assertTrue(g, g.contains("stage('Test')"));
        assertTrue(g, g.contains("stage('Deploy')"));
        assertTrue(g, g.contains("when {"));
        assertTrue(g, g.contains("post {"));
    }

    @Test public void fullPipeline_withLibrariesHelpersVars() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "vars:\n" +
                "  DEPLOY_ENV: production\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  libraries:\n" +
                "    - name: shared-lib\n" +
                "      version: main\n" +
                "  helpers:\n" +
                "    - name: notify\n" +
                "      body: \"slackSend 'build done'\"\n" +
                "  stages:\n" +
                "    - stage: Build\n" +
                "      steps:\n" +
                "        - sh: mvn package\n");
        assertTrue(g, g.contains("@Library"));
        assertTrue(g, g.contains("def notify()"));
        assertTrue(g, g.contains("def DEPLOY_ENV = 'production'"));
        // All preambles appear before pipeline block
        int libIdx = g.indexOf("@Library");
        int varIdx = g.indexOf("def DEPLOY_ENV");
        int helperIdx = g.indexOf("def notify()");
        int pipelineIdx = g.indexOf("pipeline {");
        assertTrue(libIdx < pipelineIdx);
        assertTrue(varIdx < pipelineIdx);
        assertTrue(helperIdx < pipelineIdx);
    }

    @Test public void fullPipeline_withPropertiesAndControlFlow() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "properties:\n" +
                "  - disableConcurrentBuilds: {}\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: Check\n" +
                "      steps:\n" +
                "        - if:\n" +
                "            condition: \"env.BRANCH_NAME == 'main'\"\n" +
                "            steps:\n" +
                "              - sh: deploy\n" +
                "            else:\n" +
                "              - echo: skipping deploy\n" +
                "        - try:\n" +
                "            steps:\n" +
                "              - sh: risky\n" +
                "            catch:\n" +
                "              - echo: recovered\n" +
                "            finally:\n" +
                "              - sh: cleanup\n");
        assertTrue(g, g.contains("properties(["));
        assertTrue(g, g.contains("if (env.BRANCH_NAME == 'main')"));
        assertTrue(g, g.contains("try {"));
        assertTrue(g, g.contains("} finally {"));
    }

    // ========================================================================
    // ========================================================================
    // $class Map Handling
    // ========================================================================

    @Test public void checkout_classGitSCM_emitsMapLiteral() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: Clone\n" +
                "      steps:\n" +
                "        - checkout:\n" +
                "            $class: GitSCM\n" +
                "            branches:\n" +
                "              - name: \"*/main\"\n" +
                "            userRemoteConfigs:\n" +
                "              - url: \"https://github.com/org/app.git\"\n" +
                "                credentialsId: github-creds\n" +
                "            extensions:\n" +
                "              - $class: RelativeTargetDirectory\n" +
                "                relativeTargetDir: main-repo\n");
        assertTrue(g, g.contains("checkout("));
        assertTrue(g, g.contains("'$class': 'GitSCM'"));
        assertTrue(g, g.contains("branches: [[name: '*/main']]"));
        assertTrue(g, g.contains("url: 'https://github.com/org/app.git'"));
        assertTrue(g, g.contains("credentialsId: 'github-creds'"));
        assertTrue(g, g.contains("'$class': 'RelativeTargetDirectory'"));
        assertTrue(g, g.contains("relativeTargetDir: 'main-repo'"));
    }

    @Test public void checkout_classGitSCM_withCloneOption() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: Clone\n" +
                "      steps:\n" +
                "        - checkout:\n" +
                "            $class: GitSCM\n" +
                "            branches:\n" +
                "              - name: \"*/main\"\n" +
                "            userRemoteConfigs:\n" +
                "              - url: \"https://github.com/org/app.git\"\n" +
                "            extensions:\n" +
                "              - $class: CloneOption\n" +
                "                depth: 1\n" +
                "                shallow: true\n" +
                "                noTags: true\n" +
                "                timeout: 10\n");
        assertTrue(g, g.contains("checkout("));
        assertTrue(g, g.contains("depth: 1"));
        assertTrue(g, g.contains("shallow: true"));
        assertTrue(g, g.contains("noTags: true"));
        assertTrue(g, g.contains("timeout: 10"));
    }

    @Test public void checkout_scm_stillWorks() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: S\n" +
                "      steps:\n" +
                "        - checkout: scm\n");
        assertTrue(g, g.contains("checkout scm"));
    }

    @Test public void genericStep_withMapParams_emitsNamedParams() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: S\n" +
                "      steps:\n" +
                "        - somePlugin:\n" +
                "            param1: value1\n" +
                "            param2: true\n" +
                "            param3: 42\n");
        assertTrue(g, g.contains("somePlugin("));
        assertTrue(g, g.contains("param1: 'value1'"));
        assertTrue(g, g.contains("param2: true"));
        assertTrue(g, g.contains("param3: 42"));
    }

    @Test public void genericStep_withNestedMaps_emitsGroovyLiterals() throws Exception {
        String g = groovy(
                "schemaVersion: 1\n" +
                "pipeline:\n" +
                "  agent: any\n" +
                "  stages:\n" +
                "    - stage: S\n" +
                "      steps:\n" +
                "        - somePlugin:\n" +
                "            $class: MyClass\n" +
                "            config:\n" +
                "              key: val\n" +
                "            items:\n" +
                "              - first\n" +
                "              - second\n");
        assertTrue(g, g.contains("somePlugin("));
        assertTrue(g, g.contains("'$class': 'MyClass'"));
        assertTrue(g, g.contains("config: [key: 'val']"));
        assertTrue(g, g.contains("items: ['first', 'second']"));
    }

    // ========================================================================
    // Helpers
    // ========================================================================

    private static void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }
}
