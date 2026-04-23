import { test, expect, type Page } from '@playwright/test';

const JENKINS_URL = 'http://localhost:8080/jenkins';
const PREVIEW_URL = `${JENKINS_URL}/pipeline-as-yaml-ng/`;
const SS_DIR = 'test-results/invalid-yaml-screenshots';

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

async function gotoPreview(page: Page) {
  await page.goto(PREVIEW_URL);
  await page.waitForLoadState('networkidle');
}

async function fillAndValidate(page: Page, yaml: string) {
  const input = page.locator('#yaml-input');
  await input.fill(yaml);
  await page.locator('#btn-validate').click();
  // Wait for the output to change from "Validating..."
  await expect(page.locator('#output-area')).not.toHaveText('Validating...', { timeout: 10000 });
}

async function fillAndGenerate(page: Page, yaml: string) {
  const input = page.locator('#yaml-input');
  await input.fill(yaml);
  await page.locator('#btn-generate').click();
  // Wait for the output to change from "Generating..."
  await expect(page.locator('#output-area')).not.toHaveText('Generating...', { timeout: 10000 });
}

async function screenshot(page: Page, name: string) {
  await page.screenshot({ path: `${SS_DIR}/${name}.png`, fullPage: true });
}

// ---------------------------------------------------------------------------
// Invalid YAML test cases
// ---------------------------------------------------------------------------

test.describe('Invalid YAML Validation', () => {

  test('empty YAML shows error', async ({ page }) => {
    await gotoPreview(page);
    await fillAndValidate(page, '');
    const output = page.locator('#output-area');
    await expect(output).toContainText('empty');
    await screenshot(page, '01-empty-yaml');
  });

  test('YAML with tabs shows no parse error (tabs converted)', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '\tagent:',
      '\t\tlabel: built-in',
      '\tstages:',
      '\t\t- stage: Hello',
      '\t\t\tsteps:',
      '\t\t\t\t- echo: hello',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    // Should NOT have a parse error - tabs are converted
    await expect(output).toContainText('valid');
    await screenshot(page, '02-tabs-converted');
  });

  test('missing schemaVersion reports error', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: hello',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText('schemaVersion');
    await screenshot(page, '03-missing-schema-version');
  });

  test('missing pipeline key reports error', async ({ page }) => {
    await gotoPreview(page);
    const yaml = 'schemaVersion: 1\n';
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText('pipeline');
    await screenshot(page, '04-missing-pipeline-key');
  });

  test('missing agent reports error', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: hello',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText('agent');
    await screenshot(page, '05-missing-agent');
  });

  test('missing stages reports error', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText('stages');
    await screenshot(page, '06-missing-stages');
  });

  test('dangling quote warns', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: "hello world',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText(/[Qq]uote|[Mm]ismatch/);
    await screenshot(page, '07-dangling-quote');
  });

  test('duplicate keys warns', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: hello',
      '  agent:',
      '    docker: node:18',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText(/[Dd]uplicate/);
    await screenshot(page, '08-duplicate-keys');
  });

  test('inconsistent indentation warns', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '       steps:',
      '        - echo: hello',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText(/indent/i);
    await screenshot(page, '09-inconsistent-indent');
  });

  test('YAML parse error shows line numbers', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: hello',
      '    bad indentation here',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText(/[Pp]arse error/);
    await screenshot(page, '10-parse-error-line-numbers');
  });

  test('Groovy interpolation in include path warns', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: !include ${params.FILE}',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    // May get a parse error OR a Groovy interpolation warning
    await expect(output).toContainText(/interpolation|parse|error/i);
    await screenshot(page, '11-groovy-interpolation-include');
  });

  test('generate with invalid YAML shows error', async ({ page }) => {
    await gotoPreview(page);
    const yaml = 'this is not: [valid yaml';
    await fillAndGenerate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText(/[Ee]rror/);
    await screenshot(page, '12-generate-invalid-yaml');
  });

  test('valid YAML shows success', async ({ page }) => {
    await gotoPreview(page);
    const yaml = [
      'schemaVersion: 1',
      'pipeline:',
      '  agent:',
      '    label: built-in',
      '  stages:',
      '    - stage: Hello',
      '      steps:',
      '        - echo: hello world',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    await expect(output).toContainText('valid');
    await screenshot(page, '13-valid-yaml-success');
  });

  test('multiple errors shown together', async ({ page }) => {
    await gotoPreview(page);
    // Missing schemaVersion, missing agent, missing stages
    const yaml = [
      'pipeline:',
      '  environment:',
      '    FOO: bar',
    ].join('\n');
    await fillAndValidate(page, yaml);
    const output = page.locator('#output-area');
    // Should have multiple rows in the issues table
    const rows = output.locator('table.yaml-preview-issues tbody tr');
    await expect(rows).toHaveCount(3, { timeout: 5000 }); // schemaVersion + agent + stages
    await screenshot(page, '14-multiple-errors');
  });
});
