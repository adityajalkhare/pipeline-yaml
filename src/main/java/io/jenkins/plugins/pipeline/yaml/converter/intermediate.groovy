def appName = 'demo-app'
def buildLabel = 'linux'

def printInfo = { label ->
    echo "[${label}] App=${appName}, Build=${env.BUILD_NUMBER}"
    sh "echo 'Timestamp:' \$(date)"
}

pipeline {
    agent { label "${buildLabel}" }
    options {
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timeout(time: 60, unit: 'MINUTES')
        timestamps()
        disableConcurrentBuilds()
    }
    environment {
        APP_NAME = "${appName}"
        BUILD_STAMP = "build-${env.BUILD_NUMBER}"
        SECRET_TOKEN = credentials('secret-token-id')
    }
    parameters {
        string(name: 'DEPLOY_TARGET', defaultValue: 'staging', description: 'Target environment')
        booleanParam(name: 'SKIP_TESTS', defaultValue: false)
        choice(name: 'LOG_LEVEL', choices: ['INFO', 'DEBUG', 'WARN'])
    }
    triggers {
        pollSCM('H/15 * * * *')
    }
    stages {
        stage('Banner') {
            steps {
                echo '============================================'
                echo '=        PIPELINE EXECUTION START          ='
                echo '============================================'
                sh "echo 'Host:' \$(hostname) '| Date:' \$(date) '| User:' \$(whoami)"
                script {
                    printInfo(label: 'START')
                }
            }
        }
        stage('Greet') {
            steps {
                echo 'Hey, World!'
                sh "echo 'Timestamp:' \$(date)"
                sh "echo 'Hey, World!!!' | tr '[:lower:]' '[:upper:]'"
                echo 'Greet step done'
            }
        }
        stage('Compute Tag') {
            steps {
                script {
                    IMAGE_TAG = ({ prefix, separator ->
                    def branch = env.BRANCH_NAME ?: 'local'
                    def buildNum = env.BUILD_NUMBER ?: '0'
                    return "${prefix}${branch}${separator}${buildNum}"
                    }).call('rc-', '.')
                }
                echo "Computed tag: ${IMAGE_TAG}"
                sh "echo 'Will push image with tag ${IMAGE_TAG}'"
            }
        }
        stage('When - branch') {
            when {
                branch 'main'
            }
            steps {
                echo 'Only on main branch'
            }
        }
        stage('When - tag') {
            when {
                tag 'v*'
            }
            steps {
                echo 'Only on version tags'
            }
        }
        stage('When - expression') {
            when {
                expression { params.SKIP_TESTS == false }
            }
            steps {
                echo 'Tests not skipped'
            }
        }
        stage('When - environment') {
            when {
                environment name: 'APP_NAME', value: 'demo-app'
            }
            steps {
                echo 'APP_NAME matches'
            }
        }
        stage('When - equals') {
            when {
                equals actual: "${params.LOG_LEVEL}", expected: 'DEBUG'
            }
            steps {
                echo 'Debug logging enabled'
            }
        }
        stage('When - changelog') {
            when {
                changelog '.*RELEASE.*'
            }
            steps {
                echo 'Release commit detected'
            }
        }
        stage('When - changeset') {
            when {
                changeset 'src/**'
            }
            steps {
                echo 'Source files changed'
            }
        }
        stage('When - buildingTag') {
            when {
                buildingTag()
            }
            steps {
                echo 'This is a tag build'
            }
        }
        stage('When - triggeredBy') {
            when {
                triggeredBy 'TimerTrigger'
            }
            steps {
                echo 'Triggered by timer'
            }
        }
        stage('When - changeRequest') {
            when {
                changeRequest target: 'main'
            }
            steps {
                echo 'PR targeting main'
            }
        }
        stage('When - allOf composite') {
            when {
                allOf {
                    branch 'main'
                    expression { params.SKIP_TESTS == false }
                }
            }
            steps {
                echo 'On main AND tests not skipped'
            }
        }
        stage('When - anyOf composite') {
            when {
                anyOf {
                    branch 'main'
                    branch 'develop'
                }
            }
            steps {
                echo 'On main or develop'
            }
        }
        stage('When - not') {
            when {
                not {
                    branch 'feature/*'
                }
            }
            steps {
                echo 'Not a feature branch'
            }
        }
        stage('When - beforeAgent') {
            when {
                branch 'main'
                beforeAgent true
            }
            steps {
                echo 'Evaluated before agent allocation'
            }
        }
        stage('If-ElseIf-Else') {
            steps {
                script {
                    if (params.DEPLOY_TARGET == 'production') {
                        echo 'Production deploy'
                        sh "echo 'Extra safety checks for prod'"
                    } else if (params.DEPLOY_TARGET == 'staging') {
                        echo 'Staging deploy'
                    } else if (params.DEPLOY_TARGET == 'dev') {
                        echo 'Dev deploy'
                    } else {
                        echo "Unknown target: ${params.DEPLOY_TARGET}"
                    }
                }
            }
        }
        stage('Try-Catch-Finally') {
            steps {
                script {
                    try {
                        echo 'Attempting risky operation'
                        sh "echo 'Simulating work' && exit 0"
                    } catch (err) {
                        echo "Caught error: ${err}"
                        sh "echo 'Running recovery'"
                    } finally {
                        echo 'Cleanup runs regardless'
                    }
                }
            }
        }
        stage('While Loop') {
            steps {
                sh('echo 0 > /tmp/counter.txt')
                script {
                    while (readFile('/tmp/counter.txt').trim().toInteger() < 3) {
                        sh '''
                            CURR=$(cat /tmp/counter.txt)
                            NEXT=$((CURR + 1))
                            echo "Iteration $NEXT"
                            echo $NEXT > /tmp/counter.txt
                        '''.stripIndent()
                    }
                }
            }
        }
        stage('Each - static list') {
            steps {
                script {
                    ['alpha', 'bravo', 'charlie'].each { svc ->
                        echo "Processing service: ${svc}"
                    }
                }
            }
        }
        stage('Each - from parameter') {
            steps {
                script {
                    params.DEPLOY_TARGET.tokenize(',').each { target ->
                        echo "Deploy target: ${target}"
                    }
                }
            }
        }
        stage('Each - from env var') {
            environment {
                MODULES = 'api:web:worker'
            }
            steps {
                script {
                    env.MODULES.tokenize(':').each { mod ->
                        echo "Module: ${mod}"
                    }
                }
            }
        }
        stage('Each - from expression') {
            steps {
                script {
                    ['x', 'y', 'z'].each { letter ->
                        echo "Letter: ${letter}"
                    }
                }
            }
        }
        stage('Switch-Case') {
            steps {
                script {
                    switch (null) {
                    case 'DEBUG':
                        echo 'Verbose logging ON'
                        sh "echo 'Debug mode'"
                        break
                    case 'WARN':
                        echo 'Warning-level logging'
                        break
                    default:
                        echo 'Standard INFO logging'
                    }
                }
            }
        }
        stage('WaitUntil') {
            steps {
                script {
                    waitUntil(initialRecurrencePeriod: 1000) {
                        def __bodyResult = sh(script: 'test -f /tmp/counter.txt', returnStatus: true)
                        return __bodyResult instanceof Boolean ? __bodyResult : (__bodyResult instanceof Number ? ((Number) __bodyResult).intValue() == 0 : __bodyResult != null)
                    }
                }
            }
        }
        stage('Parallel Native') {
            parallel {
                stage('Parallel A') {
                    steps {
                        echo 'Running A'
                        sh "echo 'Task A done'"
                    }
                }
                stage('Parallel B') {
                    steps {
                        echo 'Running B'
                        sh "echo 'Task B done'"
                    }
                }
                stage('Parallel C') {
                    when {
                        expression { params.SKIP_TESTS == false }
                    }
                    steps {
                        echo 'Running C (conditional)'
                    }
                }
            }
        }
        stage('Quality Checks') {
            parallel {
                stage('Lint') {
                    steps {
                        echo 'Running linter'
                        sh "echo 'Lint: 0 errors, 2 warnings'"
                    }
                }
                stage('Security Scan') {
                    when {
                        expression { false != true }
                    }
                    steps {
                        echo 'Running security scan'
                        sh "echo 'No vulnerabilities found'"
                    }
                }
                stage('Docs Check') {
                    steps {
                        echo 'Checking documentation'
                        sh "echo 'All docs up to date'"
                    }
                }
            }
        }
        stage('Matrix') {
            matrix {
                axes {
                    axis {
                        name 'OS'
                        values 'linux', 'macos'
                    }
                    axis {
                        name 'ARCH'
                        values 'amd64', 'arm64'
                    }
                }
                excludes {
                    exclude {
                        axis {
                            name 'OS'
                            values 'macos'
                        }
                        axis {
                            name 'ARCH'
                            values 'arm64'
                        }
                    }
                }
                stages {
                    stage('Build ${OS}-${ARCH}') {
                        steps {
                            echo "Building on ${OS} / ${ARCH}"
                            sh "echo 'Compile for ${OS}-${ARCH} OK'"
                        }
                    }
                }
            }
        }
        stage('Deploy Regions') {
            steps {
                script {
                    ['us-east-1', 'eu-west-1', 'ap-southeast-1'].each { region ->
                        echo "Deploying to ${region}"
                        sh "echo 'Region ${region} deploy OK'"
                    }
                }
            }
        }
        stage('Integration') {
            stages {
                stage('Setup Fixtures') {
                    steps {
                        echo 'Loading test fixtures'
                    }
                }
                stage('Run Integration Tests') {
                    steps {
                        echo 'Running integration suite'
                        sh "echo '42 tests passed'"
                    }
                }
                stage('Teardown') {
                    steps {
                        echo 'Tearing down fixtures'
                    }
                }
            }
        }
        stage('Manual Gate') {
            input {
                message 'Proceed to production?'
                ok 'Deploy!'
                submitter 'admin,release-team'
                submitterParameter 'APPROVER'
                parameters {
                    string(name: 'RELEASE_NOTES', defaultValue: '', description: 'Optional release notes')
                }
            }
            steps {
                echo "Approved by ${APPROVER}"
                echo "Notes: ${RELEASE_NOTES}"
            }
        }
        stage('Test (unit)') {
            when {
                branch 'main'
            }
            environment {
                TEST_SUITE = 'unit'
                VERBOSE = 'true'
            }
            steps {
                echo 'Running unit tests on branch main'
                sh "echo 'Suite=unit' && echo 'Result: PASS'"
            }
            post {
                always {
                    echo 'unit stage complete'
                }
                success {
                    echo 'unit tests passed'
                }
                failure {
                    echo 'unit tests FAILED'
                }
            }
        }
        stage('Test (integration)') {
            when {
                branch 'main'
            }
            environment {
                TEST_SUITE = 'integration'
                VERBOSE = 'true'
            }
            steps {
                echo 'Running integration tests on branch main'
                sh "echo 'Suite=integration' && echo 'Result: PASS'"
            }
            post {
                always {
                    echo 'integration stage complete'
                }
                success {
                    echo 'integration tests passed'
                }
                failure {
                    echo 'integration tests FAILED'
                }
            }
        }
        stage('Deploy') {
            when {
                allOf {
                    branch 'main'
                    expression { params.DEPLOY_TARGET == 'staging' }
                }
            }
            steps {
                echo 'Deploying to staging (dry-run=false, retries=2)'
                echo "Tags: [latest, ${IMAGE_TAG}]"
                echo 'Extra environment provided: {REGION=us-east-1, REPLICAS=3}'
                sh '''
                    echo "--- Deploy simulation ---"
                    echo "Target: staging"
                    echo "Dry run: false"
                    for i in $(seq 1 2); do
                      echo "Attempt $i of 2"
                    done
                    echo "--- Deploy complete ---"
                '''.stripIndent()
            }
        }
        stage('Notify') {
            steps {
                echo "[NOTIFY] #deployments: Build ${env.BUILD_NUMBER} complete"
                echo '[NOTIFY] cc: [@oncall, @devlead]'
                sh "echo 'Notification sent at' \$(date)"
            }
        }
        stage('Approve staging') {
            input {
                message 'Deploy to staging?'
                submitter 'release-team'
            }
            options {
                timeout(time: 15, unit: 'MINUTES')
            }
            steps {
                echo 'Approved for staging by release-team'
                sh "echo 'Proceeding with staging deployment'"
            }
            post {
                always {
                    echo 'Approval gate for staging complete'
                }
                success {
                    echo 'Approval gate for staging passed'
                }
                aborted {
                    echo 'Deployment to staging was aborted'
                }
            }
        }
        stage('Cleanup') {
            steps {
                echo 'Cleaning up workspace'
                sh "echo 'Removing temp files' && echo 'Cleanup done'"
            }
            post {
                always {
                    echo 'Cleanup stage finished'
                }
            }
        }
        stage('Banner (shorthand)') {
            steps {
                echo '============================================'
                echo '=        PIPELINE EXECUTION START          ='
                echo '============================================'
                sh "echo 'Host:' \$(hostname) '| Date:' \$(date) '| User:' \$(whoami)"
            }
        }
    }
    post {
        always {
            echo 'Pipeline finished'
            sh "echo 'Total stages executed'"
        }
        success {
            echo 'BUILD SUCCESS'
        }
        failure {
            echo 'BUILD FAILED'
        }
        unstable {
            echo 'BUILD UNSTABLE'
        }
        changed {
            echo 'Build status CHANGED from previous'
        }
        fixed {
            echo 'Build is FIXED (was failing)'
        }
        regression {
            echo 'Build REGRESSED (was passing)'
        }
        aborted {
            echo 'Build was ABORTED'
        }
        unsuccessful {
            echo 'Build was UNSUCCESSFUL'
        }
        cleanup {
            echo 'Final cleanup'
            sh "echo 'Workspace cleaned'"
        }
    }
}
