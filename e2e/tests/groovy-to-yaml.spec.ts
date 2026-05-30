import { test, expect, type Page } from '@playwright/test';

const JENKINS_URL = 'http://localhost:8080/jenkins';
const PREVIEW_URL = `${JENKINS_URL}/pipeline-yaml/`;
const SS_DIR = 'test-results/groovy-to-yaml-screenshots';

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

async function gotoPreview(page: Page) {
  await page.goto(PREVIEW_URL);
  await page.waitForLoadState('networkidle');
}

async function switchToGroovyTab(page: Page) {
  await page.locator('[data-tab="groovy-to-yaml"]').click();
  await expect(page.locator('#panel-groovy-to-yaml')).toBeVisible();
}

async function fillAndConvert(page: Page, groovy: string) {
  const input = page.locator('#groovy-input');
  await input.fill(groovy);
  await page.locator('#btn-convert').click();
  await expect(page.locator('#convert-output')).not.toHaveText('Converting...', { timeout: 10000 });
}

async function screenshot(page: Page, name: string) {
  await page.screenshot({ path: `${SS_DIR}/${name}.png`, fullPage: true });
}

// ---------------------------------------------------------------------------
// Tab switching
// ---------------------------------------------------------------------------

test.describe('Groovy to YAML Tab', () => {

  test('tab switches correctly', async ({ page }) => {
    await gotoPreview(page);
    // Tab 1 visible by default
    await expect(page.locator('#panel-yaml-to-groovy')).toBeVisible();
    await expect(page.locator('#panel-groovy-to-yaml')).toBeHidden();
    // Switch to tab 2
    await switchToGroovyTab(page);
    await expect(page.locator('#panel-groovy-to-yaml')).toBeVisible();
    await expect(page.locator('#panel-yaml-to-groovy')).toBeHidden();
    // Switch back
    await page.locator('[data-tab="yaml-to-groovy"]').click();
    await expect(page.locator('#panel-yaml-to-groovy')).toBeVisible();
    await screenshot(page, '01-tab-switch');
  });

  // ---------------------------------------------------------------------------
  // Successful conversions
  // ---------------------------------------------------------------------------

  test('minimal pipeline converts to YAML', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      '    agent any',
      '    stages {',
      "        stage('Build') {",
      '            steps {',
      "                sh 'mvn package'",
      '            }',
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('pipeline:');
    await expect(output).toContainText('agent: any');
    await expect(output).toContainText('- stage: Build');
    await expect(output).toContainText('- sh: mvn package');
    await screenshot(page, '02-minimal-pipeline');
  });

  test('multi-stage pipeline converts', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      '    agent any',
      '    stages {',
      "        stage('Build') {",
      '            steps {',
      "                sh 'mvn package'",
      '            }',
      '        }',
      "        stage('Test') {",
      '            steps {',
      "                sh 'mvn verify'",
      '            }',
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('- stage: Build');
    await expect(output).toContainText('- stage: Test');
    await screenshot(page, '03-multi-stage');
  });

  test('docker agent converts', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      "    agent { docker { image 'maven:3.8' } }",
      '    stages {',
      "        stage('S') {",
      '            steps {',
      "                echo 'hi'",
      '            }',
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('docker:');
    await expect(output).toContainText('image:');
    await expect(output).toContainText('maven:3.8');
    await screenshot(page, '04-docker-agent');
  });

  test('environment converts', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      '    agent any',
      '    environment {',
      "        APP = 'myapp'",
      "        VERSION = '1.0'",
      '    }',
      '    stages {',
      "        stage('S') {",
      '            steps {',
      "                echo 'hi'",
      '            }',
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('environment:');
    await expect(output).toContainText('APP:');
    await expect(output).toContainText('VERSION:');
    await screenshot(page, '05-environment');
  });

  test('named-param step converts', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      '    agent any',
      '    stages {',
      "        stage('S') {",
      '            steps {',
      "                junit(testResults: '**/surefire-reports/*.xml', allowEmptyResults: true)",
      '            }',
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('junit:');
    await expect(output).toContainText('testResults:');
    await screenshot(page, '06-named-params');
  });

  test('post section converts', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'pipeline {',
      '    agent any',
      '    stages {',
      "        stage('S') {",
      '            steps {',
      "                sh 'build.sh'",
      '            }',
      '        }',
      '    }',
      '    post {',
      '        always {',
      "            echo 'done'",
      '        }',
      '        failure {',
      "            echo 'failed'",
      '        }',
      '    }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('post:');
    await expect(output).toContainText('always:');
    await expect(output).toContainText('failure:');
    await screenshot(page, '07-post');
  });

  // ---------------------------------------------------------------------------
  // Error cases
  // ---------------------------------------------------------------------------

  test('empty input shows error', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, '');
    const output = page.locator('#convert-output');
    await expect(output).toContainText('error', { ignoreCase: true });
    await screenshot(page, '08-empty-input');
  });

  test('non-pipeline Groovy shows scripted fallback', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, "node { sh 'hello' }");
    const output = page.locator('#convert-output');
    // Phase 2: scripted node() is parsed into scripted: YAML
    await expect(output).toContainText('scripted');
    await screenshot(page, '09-non-pipeline');
  });

  // ---------------------------------------------------------------------------
  // Phase 2: Scripted pipeline Groovy -> YAML
  // ---------------------------------------------------------------------------

  test.skip('scripted node() with stage converts to scripted: YAML', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      "node('linux') {",
      "  stage('Build') {",
      "    sh 'mvn package'",
      '  }',
      "  stage('Test') {",
      "    sh 'mvn test'",
      '  }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('scripted:');
    await expect(output).toContainText('agent: linux');
    await expect(output).toContainText('stage: Build');
    await expect(output).toContainText('stage: Test');
    await screenshot(page, '12-scripted-basic');
  });

  test.skip('scripted try/catch/finally converts to post:', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    await fillAndConvert(page, [
      'node {',
      '  try {',
      "    stage('Build') { sh 'mvn package' }",
      '  } catch (err) {',
      "    sh 'echo failed'",
      '    throw err',
      '  } finally {',
      "    sh 'echo done'",
      '  }',
      '}',
    ].join('\n'));
    const output = page.locator('#convert-output');
    await expect(output).toContainText('scripted:');
    await expect(output).toContainText('post:');
    await expect(output).toContainText('failure:');
    await expect(output).toContainText('always:');
    await screenshot(page, '13-scripted-post');
  });

  // ---------------------------------------------------------------------------
  // Round-trip: YAML -> Groovy (tab 1) -> YAML (tab 2)
  // ---------------------------------------------------------------------------

  test('round-trip: generate Groovy then convert back', async ({ page }) => {
    await gotoPreview(page);

    // Tab 1: fill YAML, generate Groovy
    const yaml = [
      'pipeline:',
      '  agent: any',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: world',
    ].join('\n');
    await page.locator('#yaml-input').fill(yaml);
    await page.locator('#btn-generate').click();
    await expect(page.locator('#output-area')).not.toHaveText('Generating...', { timeout: 10000 });

    // Grab the generated Groovy
    const groovyText = await page.locator('#output-area').textContent();
    expect(groovyText).toContain('pipeline {');

    // Tab 2: paste the Groovy, convert
    await switchToGroovyTab(page);
    await fillAndConvert(page, groovyText!);

    const output = page.locator('#convert-output');
    await expect(output).toContainText('pipeline:');
    await expect(output).toContainText('agent: any');
    await expect(output).toContainText('- stage: Hello');
    await expect(output).toContainText('- echo: world');
    await screenshot(page, '10-round-trip');
  });

  // ---------------------------------------------------------------------------
  // Default placeholder Groovy converts
  // ---------------------------------------------------------------------------

  test('default placeholder Groovy converts on page load', async ({ page }) => {
    await gotoPreview(page);
    await switchToGroovyTab(page);
    // The tab pre-fills with a sample pipeline; click Convert
    await page.locator('#btn-convert').click();
    await expect(page.locator('#convert-output')).not.toHaveText('Click Convert to YAML to see results here.', { timeout: 10000 });
    const output = page.locator('#convert-output');
    await expect(output).toContainText('pipeline:');
    await expect(output).toContainText('- stage: Build');
    await screenshot(page, '11-default-groovy');
  });
});
