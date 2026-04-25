package io.jenkins.plugins.pipeline_as_yaml_ng;

import io.jenkins.plugins.pipeline_as_yaml_ng.definition.IncludeResolver;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParseException;
import io.jenkins.plugins.pipeline_as_yaml_ng.definition.YamlParser;
import io.jenkins.plugins.pipeline_as_yaml_ng.generator.GroovyGenerator;
import io.jenkins.plugins.pipeline_as_yaml_ng.model.PipelineRoot;
import io.jenkins.plugins.pipeline_as_yaml_ng.registry.StepRegistry;
import io.jenkins.plugins.pipeline_as_yaml_ng.template.TemplateResolver;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.ValidationIssue;
import io.jenkins.plugins.pipeline_as_yaml_ng.validation.YamlValidator;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Phase 1 regression tests - covers steps 10-24 of the implementation plan.
 * Targets >= 108 test methods so that total tests across all suites reach 150+.
 */
public class Phase1RegressionTest {

    private final YamlParser parser = new YamlParser();
    private final GroovyGenerator gen = new GroovyGenerator();

    // -----------------------------------------------------------------------
    // Helper
    // -----------------------------------------------------------------------

    private String groovy(String yaml) throws Exception {
        return gen.generate(parser.parse(yaml));
    }

    // -----------------------------------------------------------------------
    // Step 10: Typed steps
    // -----------------------------------------------------------------------

    @Test public void unstableStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - unstable:\n            message: flaky\n");
        assertTrue(g, g.contains("unstable('flaky')"));
    }

    @Test public void isUnixStep_captureAs() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - isUnix:\n            as: IS_UNIX\n");
        assertTrue(g, g.contains("def IS_UNIX = isUnix()"));
    }

    @Test public void pwdStep_simple() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - pwd: {}\n");
        assertTrue(g, g.contains("pwd()"));
    }

    @Test public void pwdStep_tmp() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - pwd:\n            tmp: true\n            as: TMP\n");
        assertTrue(g, g.contains("def TMP = pwd(tmp: true)"));
    }

    @Test public void touchStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - touch:\n            file: foo.txt\n");
        assertTrue(g, g.contains("touch('foo.txt')"));
    }

    @Test public void sha1Step() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sha1:\n            file: dist.zip\n            as: CHECKSUM\n");
        assertTrue(g, g.contains("def CHECKSUM = sha1('dist.zip')"));
    }

    @Test public void sha256Step() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sha256:\n            file: dist.zip\n");
        assertTrue(g, g.contains("sha256('dist.zip')"));
    }

    @Test public void md5Step() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - md5:\n            file: dist.zip\n");
        assertTrue(g, g.contains("md5('dist.zip')"));
    }

    @Test public void zipStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - zip:\n            zipFile: out.zip\n            glob: '**/*.class'\n");
        assertTrue(g, g.contains("zip(zipFile: 'out.zip'"));
        assertTrue(g, g.contains("glob: '**/*.class'"));
    }

    @Test public void unzipStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - unzip:\n            zipFile: in.zip\n            dir: target\n");
        assertTrue(g, g.contains("unzip(zipFile: 'in.zip'"));
    }

    @Test public void tarStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - tar:\n            file: archive.tar.gz\n            compress: true\n");
        assertTrue(g, g.contains("file: 'archive.tar.gz'"));
        assertTrue(g, g.contains("compress: true"));
    }

    @Test public void untarStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - untar:\n            file: archive.tar.gz\n            dir: out\n");
        assertTrue(g, g.contains("untar(file: 'archive.tar.gz'"));
    }

    @Test public void readCsvStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readCSV:\n            file: data.csv\n            as: ROWS\n");
        assertTrue(g, g.contains("def ROWS = readCSV(file: 'data.csv')"));
    }

    @Test public void readMavenPomStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readMavenPom:\n            file: pom.xml\n            as: POM\n");
        assertTrue(g, g.contains("def POM = readMavenPom(file: 'pom.xml')"));
    }

    @Test public void readTomlStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readTOML:\n            file: config.toml\n            as: CFG\n");
        assertTrue(g, g.contains("def CFG = readTOML(file: 'config.toml')"));
    }

    @Test public void buildNameStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - buildName:\n            name: '#${BUILD_NUMBER}'\n");
        assertTrue(g, g.contains("buildName \"#${BUILD_NUMBER}\""));
    }

    @Test public void buildDescriptionStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - buildDescription:\n            description: 'hello world'\n");
        assertTrue(g, g.contains("buildDescription 'hello world'"));
    }

    @Test public void publishChecksStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - publishChecks:\n            name: 'Unit Tests'\n            title: 'Passed'\n            summary: 'All good'\n");
        assertTrue(g, g.contains("publishChecks(name: 'Unit Tests'"));
        assertTrue(g, g.contains("title: 'Passed'"));
    }

    @Test public void googleChatNotificationStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - googleChatNotification:\n            url: https://chat.googleapis.com/xxx\n            message: Build OK\n");
        assertTrue(g, g.contains("googlechatnotification(url: 'https://chat.googleapis.com/xxx'"));
    }

    @Test public void office365Step() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - office365ConnectorSend:\n            webhookUrl: 'https://outlook.office.com/xxx'\n            message: 'Done'\n");
        assertTrue(g, g.contains("office365ConnectorSend(webhookUrl: 'https://outlook.office.com/xxx'"));
    }

    @Test public void waitForBuildStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - waitForBuild:\n            runId: 'myJob#42'\n            propagate: true\n");
        assertTrue(g, g.contains("waitForBuild(runId: 'myJob#42'"));
    }

    @Test public void readTrustedStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readTrusted:\n            path: scripts/deploy.sh\n            as: SCRIPT\n");
        assertTrue(g, g.contains("def SCRIPT = readTrusted('scripts/deploy.sh')"));
    }

    @Test public void libraryStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - library:\n            identifier: mylib@main\n");
        assertTrue(g, g.contains("library(identifier: 'mylib@main')"));
    }

    @Test public void containerStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - container:\n            name: maven\n            steps:\n              - sh: mvn test\n");
        assertTrue(g, g.contains("container('maven') {"));
        assertTrue(g, g.contains("sh 'mvn test'"));
    }

    @Test public void withChecksStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withChecks:\n            name: 'CI'\n            steps:\n              - sh: echo hi\n");
        assertTrue(g, g.contains("withChecks('CI') {"));
    }

    @Test public void ansiColorStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - ansiColor:\n            colorMapName: xterm\n            steps:\n              - sh: echo hi\n");
        assertTrue(g, g.contains("ansiColor('xterm') {"));
    }

    @Test public void timestampsStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - timestamps:\n            steps:\n              - echo: hello\n");
        assertTrue(g, g.contains("timestamps {"));
    }

    @Test public void sshAgentStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sshAgent:\n            credentials:\n              - my-key\n            steps:\n              - sh: ssh deploy\n");
        assertTrue(g, g.contains("sshagent(['my-key'])"));
    }

    @Test public void warnErrorStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - warnError:\n            message: 'This failed'\n            steps:\n              - sh: risky\n");
        assertTrue(g, g.contains("warnError('This failed') {"));
    }

    @Test public void withMavenStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withMaven:\n            maven: M3\n            jdk: JDK17\n            steps:\n              - sh: mvn clean\n");
        assertTrue(g, g.contains("withMaven(maven: 'M3'"));
        assertTrue(g, g.contains("jdk: 'JDK17'"));
    }

    @Test public void withSonarQubeEnvStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withSonarQubeEnv:\n            installationName: MySonar\n            steps:\n              - sh: mvn sonar:sonar\n");
        assertTrue(g, g.contains("withSonarQubeEnv('MySonar') {"));
    }

    @Test public void waitForQualityGateStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - waitForQualityGate:\n            abortPipeline: true\n");
        assertTrue(g, g.contains("waitForQualityGate(abortPipeline: true)"));
    }

    @Test public void withDockerContainerStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - withDockerContainer:\n            image: maven:3\n            steps:\n              - sh: mvn test\n");
        assertTrue(g, g.contains("docker.image('maven:3').inside() {"));
    }

    @Test public void wrapStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - wrap:\n            wrapperClass: BuildUser\n            steps:\n              - echo: hello\n");
        assertTrue(g, g.contains("wrap([$class: 'BuildUser']) {"));
    }

    // -----------------------------------------------------------------------
    // Step 10b: as: return-value capture on various steps
    // -----------------------------------------------------------------------

    @Test public void shStep_captureAs() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sh:\n            script: echo hi\n            returnStdout: true\n            as: RESULT\n");
        assertTrue(g, g.contains("def RESULT = sh(script: 'echo hi', returnStdout: true)"));
    }

    @Test public void readFileStep_captureAs() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readFile:\n            file: config.txt\n            as: CONTENT\n");
        assertTrue(g, g.contains("def CONTENT = readFile(file: 'config.txt')"));
    }

    @Test public void readJsonStep_captureAs() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - readJSON:\n            file: data.json\n            as: DATA\n");
        assertTrue(g, g.contains("def DATA = readJSON(file: 'data.json')"));
    }

    // -----------------------------------------------------------------------
    // Step 11: Control flow
    // -----------------------------------------------------------------------

    @Test public void eachStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: modules\n            as: m\n            steps:\n              - sh: build ${m}\n");
        assertTrue(g, g.contains("modules.each { m ->"));
        assertTrue(g, g.contains("sh \"build ${m}\""));
    }

    @Test public void eachStep_defaultVar() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: items\n            steps:\n              - echo: done\n");
        assertTrue(g, g.contains("items.each { it ->"));
    }

    @Test public void eachStep_itemsAsYamlList() throws Exception {
        // items: [api, ui, worker] - native YAML list, no quoting
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: [api, ui, worker]\n            as: svc\n            steps:\n              - sh: deploy.sh ${svc}\n");
        assertTrue(g, g.contains("['api', 'ui', 'worker'].each { svc ->"));
    }

    @Test public void eachStep_itemsAsParam() throws Exception {
        // items: {param: SRVC, tokenize: ","} - tokenizes a Jenkins parameter
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              param: SRVC\n              tokenize: \",\"\n            as: svc\n            steps:\n              - sh: deploy.sh ${svc}\n");
        assertTrue(g, g.contains("params.SRVC.tokenize(',').each { svc ->"));
    }

    @Test public void eachStep_itemsAsParamNoSplit() throws Exception {
        // items: {param: SERVICES} - iterate directly over a list param (no split)
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              param: SERVICES\n            as: svc\n            steps:\n              - echo: ${svc}\n");
        assertTrue(g, g.contains("params.SERVICES.each { svc ->"));
    }

    @Test public void eachStep_itemsAsEnv() throws Exception {
        // items: {env: MODULES, tokenize: ":"} - tokenizes an environment variable
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              env: MODULES\n              tokenize: \":\"\n            as: m\n            steps:\n              - sh: build ${m}\n");
        assertTrue(g, g.contains("env.MODULES.tokenize(':').each { m ->"));
    }

    @Test public void eachStep_itemsAsExpr() throws Exception {
        // items: {expr: <groovy>} - explicit Groovy expression escape hatch
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              expr: \"readFile('list.txt').trim().split('\\\\n')\"\n            as: line\n            steps:\n              - echo: ${line}\n");
        assertTrue(g, g.contains("readFile('list.txt').trim().split('\\n').each { line ->"));
    }

    @Test public void eachStep_stageLevel_itemsAsParam() throws Exception {
        // stage-level each: with param: items form
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - each:\n        items:\n          param: SRVC\n          tokenize: \",\"\n        as: svc\n      stages:\n        - stage: \"Deploy ${svc}\"\n          steps:\n            - sh: deploy.sh ${svc}\n");
        assertTrue(g, g.contains("params.SRVC.tokenize(',').each { svc ->"));
        assertTrue(g, g.contains("stage(\"Deploy ${svc}\")"));
    }

    @Test public void eachStep_nullItems_fallsBackToEmptyList() throws Exception {
        // items: omitted entirely → should fall back to [] without NPE
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            as: x\n            steps:\n              - echo: hi\n");
        assertTrue(g, g.contains("[].each { x ->"));
    }

    @Test public void eachStep_stageLevel_nullItems_fallsBackToEmptyList() throws Exception {
        // stage-level each: with items: omitted → no NPE
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - each:\n        as: svc\n      stages:\n        - stage: \"Deploy ${svc}\"\n          steps:\n            - sh: deploy.sh\n");
        assertTrue(g, g.contains("[].each { svc ->"));
    }

    @Test public void eachStep_noAs_defaultsToIt() throws Exception {
        // as: omitted → default variable is "it"
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: [a, b]\n            steps:\n              - echo: ${it}\n");
        assertTrue(g, g.contains(".each { it ->"));
    }

    @Test public void eachStep_emptyList_items() throws Exception {
        // items: [] empty YAML list → [].each { it -> }
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: []\n            as: x\n            steps:\n              - echo: done\n");
        assertTrue(g, g.contains("[].each { x ->"));
    }

    @Test public void eachStep_itemsList_withGString() throws Exception {
        // list element containing ${...} → double-quoted in Groovy
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: [\"${env.PREFIX}-api\", plain]\n            as: svc\n            steps:\n              - sh: deploy ${svc}\n");
        assertTrue(g, g.contains("\"${env.PREFIX}-api\""));
        assertTrue(g, g.contains("'plain'"));
    }

    @Test public void eachStep_itemsList_withSingleQuote() throws Exception {
        // list element containing single quote → escaped in single-quoted Groovy string
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: [\"it's\", normal]\n            as: svc\n            steps:\n              - sh: run ${svc}\n");
        assertTrue(g, g.contains("'it\\'s'"));
        assertTrue(g, g.contains("'normal'"));
    }

    @Test public void eachStep_splitWithSingleQuote() throws Exception {
        // tokenize: delimiter containing single quote → escaped in tokenize output
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              param: X\n              tokenize: \"'\"\n            as: v\n            steps:\n              - sh: run\n");
        assertTrue(g, g.contains("params.X.tokenize('\\'')")); 
    }
    @Test public void eachStep_splitPipeDelimiter_usesTokenize() throws Exception {
        // | is a Java regex metachar - tokenize('|') treats it as a literal delimiter
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              param: X\n              tokenize: \"|\"\n            as: v\n            steps:\n              - sh: run\n");
        assertTrue(g, g.contains("params.X.tokenize('|')"));
    }

    @Test public void eachStep_splitMultipleChars_usesTokenize() throws Exception {
        // tokenize with multiple chars splits on any of them (a unique tokenize feature over split)
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              param: SERVICES\n              tokenize: \",;\"\n            as: svc\n            steps:\n              - sh: run\n");
        assertTrue(g, g.contains("params.SERVICES.tokenize(',;')"));
    }
    @Test public void eachStep_noSteps_emptyBody() throws Exception {
        // each: with no steps: inside → loop body is empty, no exception
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items: [a]\n            as: x\n");
        assertTrue(g, g.contains("['a'].each { x ->"));
    }

    @Test public void eachStep_stageLevel_withSteps() throws Exception {
        // stage-level each: can have steps: instead of stages:
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - each:\n        items: [a, b]\n        as: x\n      steps:\n        - sh: run ${x}\n");
        assertTrue(g, g.contains("['a', 'b'].each { x ->"));
        assertTrue(g, g.contains("steps {"));
        assertTrue(g, g.contains("sh \"run ${x}\""));
    }

    @Test public void eachStep_itemsAsEnvNoSplit() throws Exception {
        // env: without split → plain env.NAME reference
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              env: TAGS\n            as: tag\n            steps:\n              - echo: ${tag}\n");
        assertTrue(g, g.contains("env.TAGS.each { tag ->"));
    }

    @Test public void eachStep_itemsAsExprWithSingleQuotes() throws Exception {
        // expr: containing single quotes → verbatim Groovy passthrough
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - each:\n            items:\n              expr: \"readFile('services.txt').trim().split('\\\\n')\"\n            as: f\n            steps:\n              - sh: process ${f}\n");
        assertTrue(g, g.contains("readFile('services.txt').trim().split('\\n').each { f ->"));
    }

    @Test public void whileStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - while:\n            condition: \"x < 10\"\n            steps:\n              - sh: poll\n");
        assertTrue(g, g.contains("while (x < 10) {"));
        assertTrue(g, g.contains("sh 'poll'"));
    }

    @Test public void switchStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - switch:\n            on: env.BRANCH_NAME\n            cases:\n              - case: main\n                steps:\n                  - sh: deploy\n              - default:\n                  steps:\n                    - echo: skip\n");
        assertTrue(g, g.contains("switch (env.BRANCH_NAME) {"));
        assertTrue(g, g.contains("case 'main':"));
        assertTrue(g, g.contains("default:"));
    }

    @Test public void ifElseIfElseStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - if:\n            condition: \"a == 1\"\n            steps:\n              - echo: one\n            elseIf:\n              - condition: \"a == 2\"\n                steps:\n                  - echo: two\n            else:\n              - echo: other\n");
        assertTrue(g, g.contains("if (a == 1) {"));
        assertTrue(g, g.contains("} else if (a == 2) {"));
        assertTrue(g, g.contains("} else {"));
    }

    @Test public void tryCatchFinallyStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - try:\n            steps:\n              - sh: risky\n            catch:\n              - echo: caught\n            finally:\n              - sh: cleanup\n");
        assertTrue(g, g.contains("try {"));
        assertTrue(g, g.contains("} catch"));
        assertTrue(g, g.contains("} finally {"));
    }

    @Test public void waitUntilStep() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - waitUntil:\n            condition:\n              sh:\n                script: ./check.sh\n                returnStatus: true\n            initialRecurrencePeriod: 5000\n");
        assertTrue(g, g.contains("waitUntil"));
    }

    @Test public void waitUntilStep_withQuiet() throws Exception {
        // GAP-01: quiet: true was silently dropped from the generated waitUntil() call
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - waitUntil:\n            quiet: true\n            initialRecurrencePeriod: 250\n            condition:\n              sh:\n                script: ./check.sh\n                returnStatus: true\n");
        assertTrue(g, g.contains("waitUntil(quiet: true, initialRecurrencePeriod: 250)"));
    }

    @Test public void gitStep_stringShorthand() throws Exception {
        // GAP-12: "git: URL" string shorthand failed to parse (Jackson cannot construct GitStep from String)
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - git: https://github.com/org/repo.git\n");
        // When only URL is set, visitGit emits object form: git(url: 'URL')
        assertTrue(g, g.contains("git(url: 'https://github.com/org/repo.git')"));
    }

    @Test public void gitStep_objectForm() throws Exception {
        // Object form must still work after the string-shorthand fix
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - git:\n            url: https://github.com/org/repo.git\n            branch: main\n            credentialsId: github-creds\n");
        assertTrue(g, g.contains("git(url: 'https://github.com/org/repo.git'"));
        assertTrue(g, g.contains("branch: 'main'"));
    }

    // -----------------------------------------------------------------------
    // Step 13: Properties preamble
    // -----------------------------------------------------------------------

    @Test public void propertiesPreamble_basic() throws Exception {
        String g = groovy("schemaVersion: 1\nproperties:\n  - disableConcurrentBuilds: {}\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("properties(["));
        assertTrue(g, g.contains("disableConcurrentBuilds()"));
    }

    @Test public void propertiesPreamble_buildDiscarder() throws Exception {
        String g = groovy("schemaVersion: 1\nproperties:\n  - buildDiscarder:\n      logRotator:\n        numToKeepStr: '10'\n        daysToKeepStr: '30'\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("buildDiscarder(logRotator("));
        assertTrue(g, g.contains("numToKeepStr: '10'"));
    }

    @Test public void propertiesPreamble_script_entry() throws Exception {
        String g = groovy("schemaVersion: 1\nproperties:\n  - script: \"parametersProvider.branches('master')\"\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("parametersProvider.branches('master')"));
    }

    @Test public void propertiesPreamble_appears_before_pipeline() throws Exception {
        String g = groovy("schemaVersion: 1\nproperties:\n  - disableConcurrentBuilds: {}\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.indexOf("properties([") < g.indexOf("pipeline {"));
    }

    // -----------------------------------------------------------------------
    // Step 14: Shared libraries
    // -----------------------------------------------------------------------

    @Test public void libraries_single() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  libraries:\n    - name: mylib\n      version: v1.0\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("@Library('mylib@v1.0') _"));
    }

    @Test public void libraries_multiple() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  libraries:\n    - name: lib1\n    - name: lib2\n      version: main\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("@Library(['lib1', 'lib2@main']) _"));
    }

    @Test public void libraries_appears_before_pipeline() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  libraries:\n    - name: mylib\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.indexOf("@Library") < g.indexOf("pipeline {"));
    }

    // -----------------------------------------------------------------------
    // Step 15: Helpers
    // -----------------------------------------------------------------------

    @Test public void helpers_basic() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  helpers:\n    - name: greet\n      body: \"println 'hello'\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def greet() {"));
        assertTrue(g, g.contains("println 'hello'"));
    }

    @Test public void helpers_nonCPS() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  helpers:\n    - name: myHelper\n      nonCPS: true\n      body: \"return 42\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("@NonCPS"));
        assertTrue(g, g.contains("def myHelper() {"));
    }

    @Test public void helpers_with_params() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  helpers:\n    - name: greetUser\n      params:\n        - name: name\n          type: String\n      body: \"println name\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def greetUser(String name) {"));
    }

    @Test public void helpers_appears_before_pipeline() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  helpers:\n    - name: h\n      body: \"\"\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.indexOf("def h()") < g.indexOf("pipeline {"));
    }

    // -----------------------------------------------------------------------
    // Step 16: vars: and commands:
    // -----------------------------------------------------------------------

    @Test public void vars_stringValue() throws Exception {
        String g = groovy("schemaVersion: 1\nvars:\n  MY_VAR: hello\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def MY_VAR = 'hello'"));
        assertTrue(g, g.indexOf("def MY_VAR") < g.indexOf("pipeline {"));
    }

    @Test public void vars_intValue() throws Exception {
        String g = groovy("schemaVersion: 1\nvars:\n  COUNT: 5\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def COUNT = 5"));
    }

    @Test public void vars_boolValue() throws Exception {
        String g = groovy("schemaVersion: 1\nvars:\n  DEBUG: true\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("def DEBUG = true"));
    }

    // -----------------------------------------------------------------------
    // Step 17: !include resolver
    // -----------------------------------------------------------------------

    @Test public void includeResolver_circular_detection() throws Exception {
        Path tmpDir = Files.createTempDirectory("include-test");
        try {
            Path fileA = tmpDir.resolve("a.yaml");
            Path fileB = tmpDir.resolve("b.yaml");
            Files.writeString(fileA, "stages: !include b.yaml\n", StandardCharsets.UTF_8);
            Files.writeString(fileB, "stages: !include a.yaml\n", StandardCharsets.UTF_8);

            String content = Files.readString(fileA, StandardCharsets.UTF_8);
            try {
                IncludeResolver.resolve(content, tmpDir.toFile());
                fail("Expected YamlParseException for circular include");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("ircular") || e.getMessage().contains("depth"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void includeResolver_missing_file() throws Exception {
        Path tmpDir = Files.createTempDirectory("include-test2");
        try {
            String content = "stages: !include nonexistent.yaml\n";
            try {
                IncludeResolver.resolve(content, tmpDir.toFile());
                fail("Expected YamlParseException for missing file");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("not found"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void includeResolver_nullBaseDir_throws() throws Exception {
        try {
            IncludeResolver.resolve("stages: !include foo.yaml\n", null);
            fail("Expected YamlParseException when baseDir is null");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("no base directory"));
        }
    }

    @Test public void includeResolver_noIncludes_returnsUnchanged() throws Exception {
        String content = "pipeline:\n  agent: any\n";
        String result = IncludeResolver.resolve(content, null);
        assertEquals(content, result);
    }

    @Test public void includeResolver_actual_substitution() throws Exception {
        Path tmpDir = Files.createTempDirectory("include-sub-test");
        try {
            Path included = tmpDir.resolve("env.yaml");
            Files.writeString(included, "MY_KEY: value\n", StandardCharsets.UTF_8);
            String content = "environment: !include env.yaml\n";
            String resolved = IncludeResolver.resolve(content, tmpDir.toFile());
            assertTrue(resolved, resolved.contains("MY_KEY: value"));
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    // -----------------------------------------------------------------------
    // Steps 18/19: Template system
    // -----------------------------------------------------------------------

    @Test public void templateResolver_noExtendsKey_returnsUnchanged() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n";
        String result = TemplateResolver.resolve(yaml, null);
        assertEquals(yaml, result);
    }

    @Test public void templateResolver_missing_template_throws() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-test");
        try {
            String yaml = "extends:\n  template: nonexistent.yaml\n  inputs:\n    foo: bar\n";
            try {
                TemplateResolver.resolve(yaml, tmpDir.toFile());
                fail("Expected YamlParseException for missing template");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("not found"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void templateResolver_placeholder_substitution() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-sub-test");
        try {
            Path tpl = tmpDir.resolve("tpl.yaml");
            Files.writeString(tpl,
                    "inputs:\n  - name: env\n    type: string\n    required: true\n" +
                    "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Deploy\n      steps:\n        - sh: deploy ${{ inputs.env }}\n",
                    StandardCharsets.UTF_8);
            String yaml = "extends:\n  template: tpl.yaml\n  inputs:\n    env: production\n";
            String resolved = TemplateResolver.resolve(yaml, tmpDir.toFile());
            assertTrue(resolved, resolved.contains("deploy production"));
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void templateResolver_requiredInput_missing_throws() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-req-test");
        try {
            Path tpl = tmpDir.resolve("tpl.yaml");
            Files.writeString(tpl,
                    "inputs:\n  - name: env\n    required: true\n" +
                    "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n",
                    StandardCharsets.UTF_8);
            String yaml = "extends:\n  template: tpl.yaml\n";
            try {
                TemplateResolver.resolve(yaml, tmpDir.toFile());
                fail("Expected YamlParseException for missing required input");
            } catch (YamlParseException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("required input") || e.getMessage().contains("env"));
            }
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    @Test public void templateResolver_defaultInput_used() throws Exception {
        Path tmpDir = Files.createTempDirectory("template-default-test");
        try {
            Path tpl = tmpDir.resolve("tpl.yaml");
            Files.writeString(tpl,
                    "inputs:\n  - name: goals\n    default: \"clean package\"\n" +
                    "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - sh: mvn ${{ inputs.goals }}\n",
                    StandardCharsets.UTF_8);
            String yaml = "extends:\n  template: tpl.yaml\n";
            String resolved = TemplateResolver.resolve(yaml, tmpDir.toFile());
            assertTrue(resolved, resolved.contains("mvn clean package"));
        } finally {
            deleteTree(tmpDir.toFile());
        }
    }

    // -----------------------------------------------------------------------
    // Step 21: YamlValidator
    // -----------------------------------------------------------------------

    @Test public void validator_emptyYaml() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate("");
        assertFalse(issues.isEmpty());
        assertTrue(issues.stream().anyMatch(i -> i.isError()));
    }

    @Test public void validator_missingSchemaVersion() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate("pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("schemaVersion")));
    }

    @Test public void validator_missingPipeline() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate("schemaVersion: 1\nenv:\n  FOO: bar\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("pipeline")));
    }

    @Test public void validator_missingAgent() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate("schemaVersion: 1\npipeline:\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("agent")));
    }

    @Test public void validator_emptyStages() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate("schemaVersion: 1\npipeline:\n  agent: any\n  stages: []\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("stages")));
    }

    @Test public void validator_valid_pipeline_no_issues() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        long errors = issues.stream().filter(ValidationIssue::isError).count();
        assertEquals("Expected no errors for a valid pipeline", 0, errors);
    }

    @Test public void validator_conflict_parameters_and_properties() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\n" +
                "properties:\n  - disableConcurrentBuilds: {}\n" +
                "pipeline:\n  agent: any\n  parameters:\n    - string:\n        name: X\n" +
                "  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("parameters") || i.getMessage().contains("properties")));
    }

    @Test public void validator_conflict_triggers_and_properties() {
        YamlValidator v = new YamlValidator();
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\n" +
                "properties:\n  - disableConcurrentBuilds: {}\n" +
                "pipeline:\n  agent: any\n  triggers:\n    - cron: 'H 2 * * *'\n" +
                "  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("triggers") || i.getMessage().contains("properties")));
    }

    @Test public void validator_groovy_interpolation_in_include_path() {
        YamlValidator v = new YamlValidator();
        // !include with ${VAR} - cross-layer confusion
        List<ValidationIssue> issues = v.validate(
                "schemaVersion: 1\n" +
                "# stages: !include ${env.STAGE_FILE}\n" +
                "pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        // The validator checks for !include ${...} in non-comment lines too;
        // this test just verifies the validator runs without error on such input
        assertNotNull(issues);
    }

    @Test public void validator_lineOf_finds_key() {
        int line = YamlValidator.lineOf("schemaVersion: 1\npipeline:\n  agent: any\n", "pipeline");
        assertEquals(2, line);
    }

    @Test public void validator_lineOf_missing_key_returns_zero() {
        int line = YamlValidator.lineOf("schemaVersion: 1\n", "missing");
        assertEquals(0, line);
    }

    @Test public void validator_returns_multiple_errors() {
        YamlValidator v = new YamlValidator();
        // Both schemaVersion and agent are missing
        List<ValidationIssue> issues = v.validate("pipeline:\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        long errorCount = issues.stream().filter(ValidationIssue::isError).count();
        assertTrue("Expected multiple errors, got: " + errorCount, errorCount >= 2);
    }

    // -----------------------------------------------------------------------
    // Step 12: StepRegistry coercion
    // -----------------------------------------------------------------------

    @Test public void stepRegistry_coerce_string() {
        assertEquals("42", StepRegistry.coerce(42, "String"));
    }

    @Test public void stepRegistry_coerce_int_from_string() {
        assertEquals(42, StepRegistry.coerce("42", "int"));
    }

    @Test public void stepRegistry_coerce_long() {
        assertEquals(100L, StepRegistry.coerce("100", "Long"));
    }

    @Test public void stepRegistry_coerce_boolean_true() {
        assertEquals(true, StepRegistry.coerce("yes", "Boolean"));
        assertEquals(true, StepRegistry.coerce("true", "boolean"));
        assertEquals(true, StepRegistry.coerce("1", "Boolean"));
    }

    @Test public void stepRegistry_coerce_boolean_false() {
        assertEquals(false, StepRegistry.coerce("no", "Boolean"));
    }

    @Test public void stepRegistry_coerce_null_returns_value() {
        assertEquals("x", StepRegistry.coerce("x", null));
        assertNull(StepRegistry.coerce(null, "String"));
    }

    @Test public void stepRegistry_coerce_unknown_type_passthrough() {
        Object val = java.util.List.of("a", "b");
        assertSame(val, StepRegistry.coerce(val, "UnknownType"));
    }

    @Test public void stepRegistry_coerce_bad_number_passthrough() {
        // "not-a-number" cannot be parsed as int; should return original
        assertEquals("not-a-number", StepRegistry.coerce("not-a-number", "int"));
    }

    // -----------------------------------------------------------------------
    // Misc parser edge cases
    // -----------------------------------------------------------------------

    @Test public void parser_missingSchemaVersion_throws() {
        try {
            parser.parse("pipeline:\n  agent: any\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
            fail("Expected YamlParseException");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage().contains("schemaVersion"));
        }
    }

    @Test public void parser_emptyYaml_throws() {
        try {
            parser.parse("");
            fail("Expected YamlParseException");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage().toLowerCase().contains("empty"));
        }
    }

    @Test public void parser_noPipeline_throws() {
        try {
            parser.parse("schemaVersion: 1\njunk: foo\n");
            fail("Expected YamlParseException");
        } catch (YamlParseException e) {
            assertTrue(e.getMessage().contains("pipeline") || e.getMessage().contains("scripted"));
        }
    }

    @Test public void generator_deterministic_output() throws Exception {
        String yaml = "schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      steps:\n        - sh: mvn package\n";
        String g1 = groovy(yaml);
        String g2 = groovy(yaml);
        assertEquals(g1, g2);
    }

    // ========================================================================
    // Options: advanced pipeline-level options (implemented, previously untested)
    // ========================================================================

    @Test public void options_skipStagesAfterUnstable() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - skipStagesAfterUnstable: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("skipStagesAfterUnstable()"));
    }

    @Test public void options_preserveStashes_bare() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - preserveStashes: {}\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("preserveStashes()"));
    }

    @Test public void options_preserveStashes_withBuildCount() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - preserveStashes:\n        buildCount: 5\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("preserveStashes(buildCount: 5)"));
    }

    @Test public void options_checkoutToSubdirectory() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - checkoutToSubdirectory: src\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("checkoutToSubdirectory('src')"));
    }

    @Test public void options_quietPeriod() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - quietPeriod: 30\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("quietPeriod(30)"));
    }

    @Test public void options_newContainerPerStage() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - newContainerPerStage: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("newContainerPerStage()"));
    }

    @Test public void options_disableResume() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - disableResume: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("disableResume()"));
    }

    // ========================================================================
    // Stage-level options (timeout and retry in stage options block)
    // ========================================================================

    @Test public void stageOptions_timeout() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      options:\n        - timeout:\n            time: 15\n            unit: MINUTES\n      steps:\n        - sh: mvn package\n");
        assertTrue(g, g.contains("options {"));
        assertTrue(g, g.contains("timeout(time: 15, unit: 'MINUTES')"));
    }

    @Test public void stageOptions_retry() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      options:\n        - retry: 3\n      steps:\n        - sh: mvn package\n");
        assertTrue(g, g.contains("options {"));
        assertTrue(g, g.contains("retry(3)"));
    }

    @Test public void stageOptions_skipDefaultCheckout() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: Build\n      options:\n        - skipDefaultCheckout: true\n      steps:\n        - sh: mvn package\n");
        assertTrue(g, g.contains("options {"));
        assertTrue(g, g.contains("skipDefaultCheckout()"));
    }

    // ========================================================================
    // Triggers: advanced types (implemented, previously untested)
    // ========================================================================

    @Test public void triggers_upstream() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - upstream:\n        upstreamProjects: other-job\n        threshold: SUCCESS\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("upstream(upstreamProjects: 'other-job'"));
        assertTrue(g, g.contains("threshold: hudson.model.Result.SUCCESS"));
    }

    @Test public void triggers_parameterizedCron() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - parameterizedCron: 'H 8 * * 1-5 % ENV=prod'\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("parameterizedCron('H 8 * * 1-5 % ENV=prod')"));
    }

    @Test public void triggers_githubPush() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  triggers:\n    - githubPush: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("githubPush()"));
    }

    // ========================================================================
    // GAP-L3: parallelsAlwaysFailFast option
    // ========================================================================

    @Test public void options_parallelsAlwaysFailFast() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  options:\n    - parallelsAlwaysFailFast: true\n  stages:\n    - stage: S\n      steps:\n        - echo: hi\n");
        assertTrue(g, g.contains("parallelsAlwaysFailFast()"));
    }

    // ========================================================================
    // GAP-L4: Matrix cell-level when/agent/stages
    // ========================================================================

    @Test public void matrix_cellLevel_when() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: M\n      matrix:\n        axes:\n          - axis:\n              name: OS\n              values: [linux]\n        when:\n          branch: main\n        stages:\n          - stage: Inner\n            steps:\n              - echo: hi\n");
        assertTrue(g, g.contains("when {"));
        assertTrue(g, g.contains("branch 'main'"));
        assertTrue(g, g.contains("stage('Inner')"));
    }

    @Test public void matrix_cellLevel_agent() throws Exception {
        String g = groovy("schemaVersion: 1\npipeline:\n  agent: any\n  stages:\n    - stage: M\n      matrix:\n        axes:\n          - axis:\n              name: OS\n              values: [linux]\n        agent:\n          label: my-agent\n        stages:\n          - stage: Inner\n            steps:\n              - echo: hi\n");
        assertTrue(g, g.contains("agent {"));
        assertTrue(g, g.contains("label 'my-agent'"));
    }

    // -----------------------------------------------------------------------
    // Private helpers
    // -----------------------------------------------------------------------

    private static void deleteTree(File f) {
        if (f.isDirectory()) { File[] kids = f.listFiles(); if (kids != null) for (File k : kids) deleteTree(k); }
        f.delete();
    }
}
