@Library(['my-shared-lib@main', 'deploy-utils']) _

def notifySlack(String msg) {
    slackSend(message: msg)
}

def APP_NAME = 'my-app'
def DEPLOY_TIMEOUT = 30
def SERVICES = ['api', 'web', 'worker']

def deployApp = { env, version ->
    sh "deploy.sh ${env} ${version}"
    echo "Deployed ${version} to ${env}"
}

properties([disableConcurrentBuilds(), buildDiscarder(logRotator(numToKeepStr: '10'))])

pipeline {
    agent {
        docker {
            image 'maven:3.9-eclipse-temurin-17'
            label 'docker-node'
            args '-v /root/.m2:/root/.m2'
            registryUrl 'https://registry.example.com'
            registryCredentialsId 'registry-creds'
            alwaysPull true
        }
    }
    options {
        timeout(time: 60, unit: 'MINUTES')
        retry(2)
        timestamps()
        skipDefaultCheckout()
        checkoutToSubdirectory('src')
        preserveStashes(buildCount: 3)
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeep: 20, daysToKeep: 30, artifactNumToKeep: 5, artifactDaysToKeep: 7))
        ansiColor('xterm')
        quietPeriod(10)
        disableResume()
        skipStagesAfterUnstable()
        newContainerPerStage()
    }
    environment {
        API_TOKEN = credentials('my-api-token')
        API_URL = "https://api.example.com/${params.ENV}"
        BUILD_ENV = 'production'
        DEPLOY_KEY = credentials('deploy-ssh-key')
    }
    parameters {
        string(name: 'VERSION', defaultValue: '1.0.0', description: 'Release version')
        booleanParam(name: 'SKIP_TESTS', defaultValue: false, description: 'Skip test execution')
        choice(name: 'ENV', choices: ['dev', 'staging', 'prod'], description: 'Target environment')
        text(name: 'RELEASE_NOTES', description: 'Release notes for this build')
        password(name: 'DEPLOY_SECRET', description: 'Deployment secret')
    }
    triggers {
        cron('H/15 * * * *')
        pollSCM('H * * * *')
        parameterizedCron('0 4 * * * %VERSION=1.0')
        upstream(upstreamProjects: 'upstream-job', threshold: hudson.model.Result.SUCCESS)
    }
    tools {
        maven 'Maven 3.9'
        jdk 'JDK 17'
    }
    stages {
        stage('Agent Types') {
            stages {
                stage('Any Agent') {
                    agent any
                    steps {
                        echo 'running on any agent'
                    }
                }
                stage('Label Agent') {
                    agent { label 'linux' }
                    steps {
                        echo 'running on linux'
                    }
                }
                stage('Node Agent With Workspace') {
                    agent {
                        node {
                            label 'builder'
                            customWorkspace '/custom/workspace'
                        }
                    }
                    steps {
                        echo 'custom workspace'
                    }
                }
                stage('Dockerfile Agent') {
                    agent {
                        dockerfile {
                            filename 'Dockerfile.build'
                            dir 'docker'
                            label 'docker-builder'
                            additionalBuildArgs '--build-arg VERSION=1.0'
                            args '-v /tmp:/tmp'
                        }
                    }
                    steps {
                        sh 'build.sh'
                    }
                }
                stage('Kubernetes Agent') {
                    agent {
                        kubernetes {
                            label 'k8s-pod'
                            defaultContainer 'maven'
                            inheritFrom 'base-pod'
                            namespace 'ci'
                            cloud 'eks-cluster'
                            yaml '''
spec:
  containers:
    - name: maven
      image: maven:3.9
      command: [sleep]
      args: [infinity]
    - name: docker
      image: docker:24
      securityContext:
        privileged: true
'''
                        }
                    }
                    steps {
                        container('maven') {
                            sh 'mvn clean package'
                        }
                        container('docker') {
                            sh 'docker build -t app .'
                        }
                    }
                }
            }
        }
        stage('When Conditions') {
            stages {
                stage('When Branch') {
                    when {
                        branch 'main'
                    }
                    steps {
                        echo 'on main branch'
                    }
                }
                stage('When Tag') {
                    when {
                        tag 'v*'
                    }
                    steps {
                        echo 'tagged release'
                    }
                }
                stage('When Expression') {
                    when {
                        expression { params.ENV == 'prod' }
                    }
                    steps {
                        echo 'production deploy'
                    }
                }
                stage('When Changelog') {
                    when {
                        changelog '.*RELEASE.*'
                    }
                    steps {
                        echo 'release commit'
                    }
                }
                stage('When Changeset') {
                    when {
                        changeset 'src/**'
                    }
                    steps {
                        echo 'source changed'
                    }
                }
                stage('When Environment') {
                    when {
                        environment name: 'BUILD_ENV', value: 'production'
                    }
                    steps {
                        echo 'production environment'
                    }
                }
                stage('When Equals') {
                    when {
                        equals actual: "${params.ENV}", expected: 'prod'
                    }
                    steps {
                        echo 'equals prod'
                    }
                }
                stage('When TriggeredBy') {
                    when {
                        triggeredBy 'TimerTrigger'
                    }
                    steps {
                        echo 'triggered by timer'
                    }
                }
                stage('When BuildingTag') {
                    when {
                        buildingTag()
                    }
                    steps {
                        echo 'building a tag'
                    }
                }
                stage('When IsRestartedRun') {
                    when {
                        isRestartedRun()
                    }
                    steps {
                        echo 'restarted run'
                    }
                }
                stage('When ChangeRequest') {
                    when {
                        changeRequest target: 'main'
                    }
                    steps {
                        echo 'pull request to main'
                    }
                }
                stage('When AllOf') {
                    when {
                        allOf {
                            branch 'main'
                            expression { params.SKIP_TESTS == false }
                            not {
                                tag 'v*'
                            }
                        }
                    }
                    steps {
                        echo 'all conditions met'
                    }
                }
                stage('When AnyOf') {
                    when {
                        anyOf {
                            branch 'main'
                            branch 'develop'
                            tag 'v*'
                        }
                    }
                    steps {
                        echo 'any branch matches'
                    }
                }
                stage('When Not') {
                    when {
                        not {
                            branch 'main'
                        }
                    }
                    steps {
                        echo 'not on main'
                    }
                }
                stage('When BeforeAgent') {
                    agent { label 'expensive-node' }
                    when {
                        branch 'main'
                        beforeAgent true
                    }
                    steps {
                        echo 'checked before allocating agent'
                    }
                }
                stage('When BeforeInput') {
                    when {
                        branch 'main'
                        beforeInput true
                    }
                    input {
                        message 'Deploy to production?'
                        id 'release-approval'
                        ok 'Deploy'
                        submitter 'ops-team'
                        submitterParameter 'APPROVER'
                    }
                    steps {
                        echo "approved by ${APPROVER}"
                    }
                }
            }
        }
        stage('Manual Approval') {
            input {
                message 'Approve release?'
                id 'release-approval'
                ok 'Release'
                submitter 'release-managers,ops-team'
                submitterParameter 'APPROVED_BY'
                parameters {
                    string(name: 'RELEASE_TAG', defaultValue: 'latest', description: 'Tag to release')
                    booleanParam(name: 'HOTFIX', defaultValue: false)
                }
            }
            steps {
                echo "Released by ${APPROVED_BY} as tag ${RELEASE_TAG}"
            }
        }
        stage('Stage Env And Tools') {
            environment {
                STAGE_TOKEN = credentials('stage-token-id')
                STAGE_VAR = 'stage-value'
            }
            tools {
                maven 'Maven 3.9'
            }
            options {
                timeout(time: 15, unit: 'MINUTES')
                retry(1)
            }
            steps {
                sh 'mvn clean install'
            }
        }
        stage('Parallel Work') {
            parallel {
                stage('Unit Tests') {
                    steps {
                        sh 'mvn test'
                        junit(testResults: '**/surefire-reports/*.xml', allowEmptyResults: true)
                    }
                }
                stage('Integration Tests') {
                    steps {
                        sh 'mvn verify -Pintegration'
                        junit(testResults: '**/failsafe-reports/*.xml')
                    }
                }
                stage('Static Analysis') {
                    steps {
                        sh 'mvn checkstyle:check pmd:check'
                    }
                }
            }
        }
        ['api', 'web', 'worker'].each { svc ->
            stage("Deploy ${svc}") {
                steps {
                    sh "deploy.sh ${svc}"
                }
            }
        }
        stage('Matrix Build') {
            matrix {
                axes {
                    axis {
                        name 'JDK'
                        values ['11', '17', '21']
                    }
                    axis {
                        name 'OS'
                        values ['linux', 'windows']
                    }
                }
                excludes {
                    exclude {
                        axis {
                            name 'JDK'
                            values ['11']
                        }
                        axis {
                            name 'OS'
                            values ['windows']
                        }
                    }
                }
            }
            steps {
                sh "mvn test -Djava.version=${JDK}"
            }
        }
        stage('Docker Pipeline') {
            stages {
                stage('Build Image') {
                    steps {
                        sh "docker build -t ${APP_NAME}:${params.VERSION} ."
                    }
                }
                stage('Push Image') {
                    steps {
                        withDockerRegistry(registry: [url: 'https://registry.example.com', credentialsId: 'registry-creds']) {
                            sh "docker push ${APP_NAME}:${params.VERSION}"
                        }
                    }
                }
                stage('Scan Image') {
                    steps {
                        sh "trivy image ${APP_NAME}:${params.VERSION}"
                    }
                }
            }
        }
        stage('Control Flow') {
            steps {
                if (params.ENV == 'prod') {
                    sh 'deploy-prod.sh'
                } else if (params.ENV == 'staging') {
                    sh 'deploy-staging.sh'
                } else if (params.ENV == 'dev') {
                    sh 'deploy-dev.sh'
                } else {
                    error 'Unknown environment'
                }
                try {
                    sh 'risky-command.sh'
                } catch (err) {
                    echo "Caught: ${err}"
                }
                try {
                    sh 'mvn deploy'
                } catch (IOException e) {
                    echo "IO error: ${e}"
                    sh 'rollback.sh'
                } finally {
                    sh 'cleanup.sh'
                    echo 'always runs'
                }
                while (retryCount < 5) {
                    sh './check-health.sh'
                    sleep(time: 10, unit: 'SECONDS')
                }
                ['api', 'web', 'worker'].each { svc ->
                    sh "deploy.sh ${svc}"
                    echo "Deployed ${svc}"
                }
                while (i < regions.size()) {
                    switch (params.ENV) {
                    case 'staging':
                    case 'preprod':
                        sh 'deploy-staging.sh'
                        break
                    case 'prod':
                        sh 'deploy-prod.sh'
                        continue
                    case 'canary':
                        sh 'deploy-canary.sh'
                        break
                    default:
                        sh 'deploy-dev.sh'
                    }
                }
                waitUntil(initialRecurrencePeriod: 250) {
                    sh(script: './health-check.sh', returnStatus: true)
                }
            }
        }
        stage('Core Steps') {
            steps {
                sh 'mvn clean package'
                def GIT_SHA = sh(script: 'git rev-parse HEAD', returnStdout: true, label: 'Get git SHA').trim()
                def TEST_STATUS = sh(script: './test.sh', returnStatus: true)
                sh '''
                    set -ex
                    mvn clean
                    mvn package
                '''.stripIndent()
                bat 'mvn clean package'
                def BAT_OUTPUT = bat(script: 'mvn test', returnStdout: true)
                powershell "Write-Host 'Hello'"
                def PS_OUTPUT = powershell(script: 'Get-ChildItem', returnStdout: true)
                echo "Build version ${params.VERSION}"
                error 'Build failed due to policy violation'
                unstable('Test coverage below threshold')
                sleep(time: 30, unit: 'SECONDS')
                sleep 5
                milestone(1)
                script {
                    def config = readJSON file: 'config.json'
                    env.DEPLOY_TARGET = config.target
                    currentBuild.displayName = "#${BUILD_NUMBER}-${params.VERSION}"
                }
            }
        }
        stage('File IO Steps') {
            steps {
                def FILE_CONTENT = readFile(file: 'version.txt', encoding: 'UTF-8')
                writeFile(file: 'output.txt', text: "Build ${params.VERSION} complete", encoding: 'UTF-8')
                def CONFIG = readJSON(file: 'config.json')
                def INLINE_CONFIG = readJSON(text: '{"key":"value"}')
                writeJSON(file: 'result.json', json: CONFIG, pretty: 2)
                def DEPLOY_CONFIG = readYaml(file: 'deploy.yaml')
                def INLINE_YAML = readYaml(text: 'key: value')
                writeYaml(file: 'output.yaml', data: DEPLOY_CONFIG)
                def PROPS = readProperties(file: 'build.properties')
                def INLINE_PROPS = readProperties(text: 'key=value\nother=data')
                def CSV_DATA = readCSV(file: 'data.csv')
                writeCSV(file: 'output.csv', records: CSV_DATA)
                def TOML_CONFIG = readTOML(file: 'config.toml')
                def JAR_FILES = findFiles(glob: '**/*.jar', excludes: '**/test*.jar')
                def HAS_POM = fileExists('pom.xml')
                touch('build-marker')
                def WORKSPACE_DIR = pwd()
                def TMP_DIR = pwd(tmp: true)
                def JAR_SHA1 = sha1('target/app.jar')
                def JAR_SHA256 = sha256('target/app.jar')
                def JAR_MD5 = md5('target/app.jar')
                zip(zipFile: 'target/app.zip', glob: 'target/*.jar', dir: 'target', archive: true, overwrite: true)
                unzip(zipFile: 'deps.zip', dir: 'lib', glob: '*.jar', quiet: true)
                tar(file: 'target/app.tar.gz', glob: 'target/*.jar', dir: 'target', compress: true, archive: true, overwrite: true)
                untar(file: 'deps.tar.gz', dir: 'lib', glob: '*.jar', quiet: true)
                deleteDir()
                def IS_UNIX = isUnix()
                def POM = readMavenPom(file: 'pom.xml')
                writeMavenPom(file: 'pom.xml', model: POM)
            }
        }
        stage('SCM Steps') {
            steps {
                checkout scm
                checkout(scm, poll: false, changelog: false)
                checkout(['$class': 'GitSCM', branches: [['name': '*/main']], userRemoteConfigs: [['url': 'https://github.com/org/app.git', 'credentialsId': 'github-creds']], extensions: [['$class': 'RelativeTargetDirectory', relativeTargetDir: 'main-repo'], ['$class': 'CloneOption', depth: 1, shallow: true, noTags: true]]])
                git(url: 'https://github.com/org/lib.git')
                git(url: 'https://github.com/org/config.git', branch: 'develop', credentialsId: 'github-creds', changelog: false, poll: false)
                def DEPLOY_SCRIPT = readTrusted('scripts/deploy.sh')
                def LIB = library(identifier: 'deploy-lib@main')
            }
        }
        stage('Artifacts And Stash') {
            steps {
                archiveArtifacts(artifacts: 'target/*.jar,target/*.war', fingerprint: true, allowEmptyArchive: true, excludes: 'target/*-sources.jar')
                stash(name: 'build-output', includes: 'target/*.jar', excludes: 'target/*-test.jar')
                unstash 'build-output'
                copyArtifacts(projectName: 'upstream-build', filter: '*.jar', target: 'lib', flatten: true, optional: false)
                fingerprint 'target/*.jar'
                unarchive(mapping: ['*.jar': 'lib/'])
                cleanWs(deleteDirs: true, notFailBuild: true)
            }
        }
        stage('Test Reporting') {
            steps {
                junit(testResults: '**/surefire-reports/*.xml', allowEmptyResults: true, keepLongStdio: true)
                publishHTML(target: [
                    allowMissing: false,
                    alwaysLinkToLastBuild: true,
                    keepAll: true,
                    reportDir: 'target/site/jacoco',
                    reportFiles: 'index.html',
                    reportName: 'Coverage Report'
                ])
                publishChecks(name: 'Unit Tests', title: 'Test Results', summary: 'All tests passed', text: 'See detailed results', status: 'COMPLETED', conclusion: 'SUCCESS')
                buildName "#${BUILD_NUMBER}-${params.VERSION}"
                buildDescription "Deployed to ${params.ENV}"
            }
        }
        stage('Notifications') {
            steps {
                mail(to: 'team@example.com', subject: "Build ${currentBuild.result}: ${env.JOB_NAME}", body: "Build URL: ${env.BUILD_URL}", cc: 'manager@example.com', bcc: 'archive@example.com', from: 'jenkins@example.com', mimeType: 'text/html')
                emailext(to: 'devs@example.com', subject: "Build result: ${currentBuild.result}", body: "Check ${env.BUILD_URL}", attachLog: true, mimeType: 'text/html')
                slackSend(message: "Build ${currentBuild.result}: ${env.JOB_NAME} ${env.BUILD_URL}", channel: '#builds', color: 'good', tokenCredentialId: 'slack-token')
                googlechatnotification(url: 'https://chat.googleapis.com/v1/spaces/XYZ/messages', message: 'Build complete', notifySuccess: true, notifyFailure: true, notifyUnstable: true, notifyAborted: false, notifyBackToNormal: true)
                office365ConnectorSend(webhookUrl: 'https://outlook.office.com/webhook/XYZ', message: 'Build done', status: 'Success', color: '00FF00')
            }
        }
        stage('Downstream And Quality') {
            steps {
                build(job: 'downstream-deploy', wait: true, propagate: true)
                def UPSTREAM_RESULT = waitForBuild(runId: 'upstream-job#42', propagate: false)
                withSonarQubeEnv('SonarQube') {
                    sh 'mvn sonar:sonar'
                }
                waitForQualityGate(abortPipeline: true, webhookSecretId: 'sonar-webhook')
            }
        }
        stage('Wrappers') {
            steps {
                withCredentials([string(variable: 'API_TOKEN', credentialsId: 'api-token'), usernamePassword(usernameVariable: 'APP_USER', passwordVariable: 'APP_PASS', credentialsId: 'app-creds'), file(variable: 'KUBECONFIG', credentialsId: 'kubeconfig'), sshUserPrivateKey(keyFileVariable: 'SSH_KEY', credentialsId: 'deploy-key', usernameVariable: 'SSH_USER', passphraseVariable: 'SSH_PASSPHRASE')]) {
                    sh "curl -H 'Authorization: Bearer ${API_TOKEN}' https://api.example.com"
                    sh "kubectl --kubeconfig=${KUBECONFIG} apply -f deploy.yaml"
                    sh "ssh -i ${SSH_KEY} ${SSH_USER}@host.example.com 'deploy.sh'"
                }
                withEnv(['PATH+EXTRA=/usr/local/bin', 'MAVEN_OPTS=-Xmx512m']) {
                    sh 'mvn package'
                }
                dir('infra/terraform') {
                    sh 'terraform init'
                    sh 'terraform apply -auto-approve'
                }
                ws('/custom/workspace') {
                    sh './build.sh'
                }
                retry(3) {
                    sh 'flaky-command.sh'
                }
                timeout(time: 10, unit: 'MINUTES') {
                    sh 'long-running-test.sh'
                }
                lock(resource: 'deploy-slot', quantity: 1) {
                    sh 'deploy.sh'
                }
                lock(label: 'gpu-node', quantity: 2) {
                    sh 'gpu-job.sh'
                }
                sshagent(['deploy-key', 'backup-key']) {
                    sh 'git push git@github.com:org/repo.git'
                }
                configFileProvider([configFile(fileId: 'maven-settings-xml', targetLocation: 'settings.xml', variable: 'MVN_SETTINGS', replaceTokens: true), configFile(fileId: 'npmrc', targetLocation: '.npmrc')]) {
                    sh 'mvn -s settings.xml package'
                }
                ansiColor('xterm') {
                    sh './colorized-script.sh'
                }
                timestamps {
                    sh './long-script.sh'
                }
                withMaven(maven: 'Maven 3.9', jdk: 'JDK 17', mavenSettingsConfig: 'my-settings', globalMavenSettingsConfig: 'global-settings', mavenLocalRepo: '.repository') {
                    sh 'mvn clean verify'
                }
                withChecks('Custom Checks Context') {
                    sh 'run-checks.sh'
                }
                docker.image('node:18-alpine').inside('-v /tmp:/tmp') {
                    sh 'npm install && npm test'
                }
                withDockerRegistry(registry: [url: 'https://registry.example.com', credentialsId: 'registry-creds']) {
                    sh 'docker pull base-image:latest'
                }
                podTemplate(label: 'dynamic-pod', defaultContainer: 'maven', inheritFrom: 'base-pod', cloud: 'eks', namespace: 'ci', yaml: '''
spec:
  containers:
    - name: maven
      image: maven:3.9
''') {
                    sh 'mvn package'
                }
                node('special-node') {
                    sh 'special-task.sh'
                }
                catchError(buildResult: 'SUCCESS', stageResult: 'FAILURE', message: 'Non-critical step failed') {
                    sh 'optional-lint.sh'
                }
                warnError('This step may fail', catchInterruptions: false) {
                    sh 'flaky-scan.sh'
                }
                wrap([$class: 'BuildUser']) {
                    echo "Run by ${BUILD_USER}"
                }
                withSonarQubeEnv('SonarQube') {
                    sh 'mvn sonar:sonar'
                }
                milestone(2)
            }
        }
        stage('Summary') {
            steps {
                buildName "#${BUILD_NUMBER} - ${params.VERSION} - ${params.ENV}"
                buildDescription "Deployed ${params.VERSION} to ${params.ENV} by ${currentBuild.getBuildCauses()[0].userId}"
                echo 'All stages complete'
            }
        }
    }
    post {
        always {
            echo 'Pipeline finished'
            cleanWs()
        }
        success {
            echo "Build ${params.VERSION} succeeded"
            slackSend(message: "SUCCESS: ${env.JOB_NAME} ${env.BUILD_URL}", color: 'good')
        }
        failure {
            echo "Build ${params.VERSION} FAILED"
            mail(to: 'oncall@example.com', subject: "FAILURE: ${env.JOB_NAME} #${BUILD_NUMBER}", body: "Check ${env.BUILD_URL}/console")
            slackSend(message: "FAILURE: ${env.JOB_NAME} ${env.BUILD_URL}", color: 'danger')
        }
        unstable {
            echo 'Build unstable'
            slackSend(message: "UNSTABLE: ${env.JOB_NAME}", color: 'warning')
        }
        changed {
            echo 'Build result changed from previous'
        }
        fixed {
            echo 'Build is back to normal'
        }
        regression {
            echo 'Build has regressed'
        }
        aborted {
            echo 'Build was aborted'
        }
        unsuccessful {
            echo 'Build did not succeed'
        }
        cleanup {
            echo 'Final cleanup'
        }
    }
}
