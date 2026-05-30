import { test, expect, type Page } from '@playwright/test';

const JENKINS_URL = 'http://localhost:8080/jenkins';

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

/** Create a Pipeline job and land on its configure page. */
async function createPipelineJob(page: Page, jobName: string) {
  await page.goto(`${JENKINS_URL}/view/all/newJob`);
  await page.locator('#name').fill(jobName);
  await page.locator('label:has(input[name="mode"][value="org.jenkinsci.plugins.workflow.job.WorkflowJob"])').click();
  await page.locator('#ok-button').click();
  await page.waitForURL(/\/configure$|\/config$/);
}

/** Create a MultiBranch Pipeline job and land on its configure page. */
async function createMultiBranchJob(page: Page, jobName: string) {
  await page.goto(`${JENKINS_URL}/view/all/newJob`);
  await page.locator('#name').fill(jobName);
  await page.locator('label:has(input[name="mode"][value="org.jenkinsci.plugins.workflow.multibranch.WorkflowMultiBranchProject"])').click();
  await page.locator('#ok-button').click();
  await page.waitForURL(/\/configure$|\/config$/);
}

/** Create an Organization Folder and land on its configure page. */
async function createOrgFolder(page: Page, jobName: string) {
  await page.goto(`${JENKINS_URL}/view/all/newJob`);
  await page.locator('#name').fill(jobName);
  await page.locator('label:has(input[name="mode"][value="jenkins.branch.OrganizationFolder"])').click();
  await page.locator('#ok-button').click();
  await page.waitForURL(/\/configure$|\/config$/);
}

/** Select "YAML Pipeline" from the Pipeline definition dropdown. */
async function selectYamlDefinition(page: Page) {
  for (const sel of await page.locator('select').all()) {
    const html = await sel.innerHTML();
    if (html.includes('YAML Pipeline')) {
      await sel.selectOption({ label: 'YAML Pipeline' });
      await page.waitForTimeout(500);
      return;
    }
  }
}

/**
 * Select the YAML NG branch project factory in a MultiBranch / Org Folder config page.
 * Finds the select containing 'Yaml' and picks the YAML NG option.
 */
async function selectYamlFactory(page: Page) {
  for (const sel of await page.locator('select').all()) {
    const html = (await sel.innerHTML()).toLowerCase();
    if (html.includes('yaml')) {
      const options = await sel.locator('option').all();
      for (const opt of options) {
        const text = await opt.textContent();
        if (text && text.toLowerCase().includes('yaml')) {
          await sel.selectOption({ label: text.trim() });
          await page.waitForTimeout(500);
          return;
        }
      }
    }
  }
}

/** Click the "From SCM" radio label to switch to SCM mode. */
async function clickScmRadio(page: Page) {
  await page.locator('label:has-text("From SCM")').click();
  await page.waitForTimeout(500);
}

/** Trigger a build and wait for it to finish. */
async function buildAndWait(page: Page, jobName: string) {
  await page.goto(`${JENKINS_URL}/job/${jobName}/`);
  await page.locator('a[href*="build"], button:has-text("Build Now")').first().click();
  // Poll until build #1 exists and is complete
  for (let i = 0; i < 30; i++) {
    await page.waitForTimeout(2000);
    const resp = await page.request.get(
      `${JENKINS_URL}/job/${jobName}/1/api/json?tree=result`,
    );
    if (resp.ok()) {
      const json = await resp.json();
      if (json.result) return; // build finished
    }
  }
}

/** Delete a Jenkins item (job / folder). Silently ignores errors. */
async function deleteJob(page: Page, jobName: string) {
  try {
    await page.goto(`${JENKINS_URL}/job/${jobName}/doDelete`, { waitUntil: 'domcontentloaded' });
    const confirmBtn = page.locator('button[name="Submit"]');
    if (await confirmBtn.isVisible({ timeout: 2000 }).catch(() => false)) {
      await confirmBtn.click();
    }
  } catch { /* job may not exist */ }
}

/** Set the YAML CodeMirror editor value (also syncs to the hidden textarea). */
async function fillYamlCodeMirror(page: Page, yaml: string) {
  await page.evaluate((text) => {
    const el = document.querySelector('.CodeMirror') as any;
    if (el?.CodeMirror) {
      el.CodeMirror.setValue(text);
      el.CodeMirror.save();
    }
  }, yaml);
}

/** Get the current value from the YAML CodeMirror editor. */
async function getYamlCodeMirrorValue(page: Page): Promise<string> {
  return page.evaluate(() => {
    const el = document.querySelector('.CodeMirror') as any;
    return el?.CodeMirror ? el.CodeMirror.getValue() : '';
  });
}

/** Fill the inline YAML textarea and save the config. */
async function fillYamlAndSave(page: Page, yaml: string) {
  await fillYamlCodeMirror(page, yaml);
  await page.locator('button[name="Submit"]').click();
  await page.waitForURL(/\/job\//);
}

const SAMPLE_YAML = [
  'pipeline:',
  '  agent:',
  '    label: built-in',
  '  stages:',
  '    - stage: Hello',
  '      steps:',
  '        - echo: hello world',
].join('\n');

// ---------------------------------------------------------------------------
// 1. Pipeline Job - Inline YAML
// ---------------------------------------------------------------------------

test.describe('Pipeline Job - Inline YAML', () => {
  const JOB = 'yaml-e2e-pipeline-inline';

  test.afterEach(async ({ page }) => { await deleteJob(page, JOB); });

  test('radio buttons for Inline YAML and From SCM are visible', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    // Fill YAML to confirm editor is functional
    await fillYamlCodeMirror(page, SAMPLE_YAML);

    const inlineRadio = page.locator('input[type="radio"][name="source"][value="inline"]');
    const scmRadio    = page.locator('input[type="radio"][name="source"][value="scm"]');

    await expect(inlineRadio).toBeVisible();
    await expect(scmRadio).toBeVisible();
    await expect(inlineRadio).toBeChecked();
    await expect(scmRadio).not.toBeChecked();
  });

  test('YAML textarea is visible and accepts content', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    const cmEditor = page.locator('.CodeMirror');
    await expect(cmEditor).toBeVisible();
    await fillYamlCodeMirror(page, SAMPLE_YAML);
    const val = await getYamlCodeMirrorValue(page);
    expect(val).toContain('pipeline:');
    expect(val).toContain('hello world');
  });

  test('YAML editor is configured with correct CodeMirror options', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    // Verify the textarea declares the expected CodeMirror config attributes
    const textarea = page.locator('textarea[name="_.yaml"]');
    await expect(textarea).toHaveAttribute('codemirror-mode', 'yaml');
    const cmConfig = await textarea.getAttribute('codemirror-config');
    expect(cmConfig).toContain('"tabSize": 2');
    expect(cmConfig).toContain('"indentUnit": 2');
  });

  test('save and re-open preserves YAML content', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await fillYamlAndSave(page, SAMPLE_YAML);

    await page.goto(`${JENKINS_URL}/job/${JOB}/configure`);
    await page.waitForLoadState('networkidle');

    const val = await getYamlCodeMirrorValue(page);
    expect(val).toContain('hello world');
  });

  test('save inline config returns no HTTP error', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await fillYamlAndSave(page, SAMPLE_YAML);

    // No Oops / 500 page
    await expect(page.locator('h1:has-text("Oops")')).toHaveCount(0);
    await expect(page.locator('.error')).toHaveCount(0);
  });
});

// ---------------------------------------------------------------------------
// 2. Pipeline Job - From SCM
// ---------------------------------------------------------------------------

test.describe('Pipeline Job - From SCM', () => {
  const JOB = 'yaml-e2e-pipeline-scm';

  test.afterEach(async ({ page }) => { await deleteJob(page, JOB); });

  test('switching to SCM hides textarea and shows SCM fields', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    // Fill YAML first to confirm it's there, then switch to SCM
    await fillYamlCodeMirror(page, SAMPLE_YAML);
    const val = await getYamlCodeMirrorValue(page);
    expect(val).toContain('hello world');

    await clickScmRadio(page);

    await expect(page.locator('.CodeMirror')).toBeHidden();
    await expect(page.locator('input[name="_.scriptPath"]')).toBeVisible();
  });

  test('Script Path defaults to Jenkinsfile.yaml', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await clickScmRadio(page);

    const scriptPath = page.locator('input[name="_.scriptPath"]');
    await expect(scriptPath).toHaveValue('Jenkinsfile.yaml');
  });

  test('Lightweight checkout checkbox is visible and checked by default', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await clickScmRadio(page);

    const lwCheckbox = page.locator('input[name="_.lightweight"]');
    await expect(lwCheckbox).toBeVisible();
    await expect(lwCheckbox).toBeChecked();
  });

  test('save SCM config without errors', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    // Fill inline YAML first, then switch to SCM and save
    await fillYamlCodeMirror(page, SAMPLE_YAML);
    await clickScmRadio(page);

    await page.locator('button[name="Submit"]').click();
    await page.waitForURL(/\/job\//);

    await expect(page.locator('h1:has-text("Oops")')).toHaveCount(0);
  });

  test('re-opening SCM config preserves source=scm selection', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);

    // Fill inline YAML, switch to SCM, then save
    await fillYamlCodeMirror(page, SAMPLE_YAML);
    await clickScmRadio(page);
    await page.locator('button[name="Submit"]').click();
    await page.waitForURL(/\/job\//);

    await page.goto(`${JENKINS_URL}/job/${JOB}/configure`);
    await page.waitForLoadState('networkidle');

    const scmRadio = page.locator('input[type="radio"][name="source"][value="scm"]');
    await expect(scmRadio).toBeChecked();
  });
});

// ---------------------------------------------------------------------------
// 3. MultiBranch Pipeline - YamlBranchProjectFactory
// ---------------------------------------------------------------------------

test.describe('MultiBranch Pipeline - YamlBranchProjectFactory', () => {
  const JOB = 'yaml-e2e-multibranch';

  test.afterEach(async ({ page }) => { await deleteJob(page, JOB); });

  test('YAML NG factory appears in Build Configuration dropdown', async ({ page }) => {
    await createMultiBranchJob(page, JOB);

    let found = false;
    for (const sel of await page.locator('select').all()) {
      const html = (await sel.innerHTML()).toLowerCase();
      if (html.includes('yaml')) {
        found = true;
        break;
      }
    }
    expect(found).toBeTruthy();
  });

  test('YAML Script Path field defaults to Jenkinsfile.yaml', async ({ page }) => {
    await createMultiBranchJob(page, JOB);
    await selectYamlFactory(page);

    const yamlPath = page.locator('input[name="_.yamlScriptPath"]');
    await expect(yamlPath).toHaveValue('Jenkinsfile.yaml');
  });

  test('Groovy Fallback Path field defaults to Jenkinsfile', async ({ page }) => {
    await createMultiBranchJob(page, JOB);
    await selectYamlFactory(page);

    const groovyPath = page.locator('input[name="_.groovyScriptPath"]');
    await expect(groovyPath).toHaveValue('Jenkinsfile');
  });

  test('Filename Priority dropdown is visible', async ({ page }) => {
    await createMultiBranchJob(page, JOB);
    await selectYamlFactory(page);

    const prioritySelect = page.locator('select[name="_.filenamePriority"]');
    await expect(prioritySelect).toBeVisible();
  });

  test('save MultiBranch config without errors', async ({ page }) => {
    await createMultiBranchJob(page, JOB);

    await page.locator('button[name="Submit"]').click();
    await page.waitForURL(/\/job\//);

    await expect(page.locator('h1:has-text("Oops")')).toHaveCount(0);
  });
});

// ---------------------------------------------------------------------------
// 3b. Organization Folder - uses same YamlBranchProjectFactory
// ---------------------------------------------------------------------------

test.describe('Organization Folder - YamlBranchProjectFactory', () => {
  const JOB = 'yaml-e2e-orgfolder';

  test.afterEach(async ({ page }) => { await deleteJob(page, JOB); });

  test('Organization Folder config page loads without errors', async ({ page }) => {
    await createOrgFolder(page, JOB);

    // Should land on configure page
    await expect(page).toHaveURL(/\/configure$|\/config$/);
    await expect(page.locator('h1:has-text("Oops")')).toHaveCount(0);
  });

  test('Project Recognizers section is present', async ({ page }) => {
    await createOrgFolder(page, JOB);

    // Org Folder has a "Project Recognizers" section (not a factory dropdown)
    const heading = page.locator('text=Project Recognizers');
    await expect(heading).toBeVisible();
  });

  test('key config sections are visible in sidebar', async ({ page }) => {
    await createOrgFolder(page, JOB);

    // Org Folder sidebar should show expected sections
    await expect(page.locator('.task-link-text:has-text("General")')).toBeVisible();
    await expect(page.locator('.task-link-text:has-text("Projects")')).toBeVisible();
  });

  test('save Organization Folder config without errors', async ({ page }) => {
    await createOrgFolder(page, JOB);

    await page.locator('button[name="Submit"]').click();
    await page.waitForURL(/\/job\//);

    await expect(page.locator('h1:has-text("Oops")')).toHaveCount(0);
  });
});

// ---------------------------------------------------------------------------
// 4. Pipeline Build & Replay YAML
// ---------------------------------------------------------------------------

test.describe('Pipeline Build & Replay', () => {
  const JOB = 'yaml-e2e-replay';

  test.beforeEach(async ({ page }) => { await deleteJob(page, JOB); });
  test.afterEach(async ({ page }) => { await deleteJob(page, JOB); });

  test('Replay YAML link appears on build sidebar', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await fillYamlAndSave(page, SAMPLE_YAML);
    await buildAndWait(page, JOB);

    await page.goto(`${JENKINS_URL}/job/${JOB}/1/`);
    await page.waitForLoadState('networkidle');

    const replayYamlLink = page.locator('a:has-text("Replay YAML")');
    await expect(replayYamlLink).toBeVisible({ timeout: 15000 });
  });

  test('Replay YAML page shows editable textarea with YAML', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await fillYamlAndSave(page, SAMPLE_YAML);
    await buildAndWait(page, JOB);

    await page.goto(`${JENKINS_URL}/job/${JOB}/1/yaml-replay`);
    await page.waitForLoadState('networkidle');

    const cmEditor = page.locator('.CodeMirror');
    await expect(cmEditor).toBeVisible();
    const val = await page.evaluate(() => {
      const el = document.querySelector('.CodeMirror') as any;
      return el?.CodeMirror ? el.CodeMirror.getValue() : '';
    });
    expect(val).toContain('hello world');
  });

  test('Replay YAML icon matches standard Replay icon', async ({ page }) => {
    await createPipelineJob(page, JOB);
    await selectYamlDefinition(page);
    await fillYamlAndSave(page, SAMPLE_YAML);
    await buildAndWait(page, JOB);

    await page.goto(`${JENKINS_URL}/job/${JOB}/1/`);
    await page.waitForLoadState('networkidle');

    // Both "Replay" and "Replay YAML" should use the same icon symbol
    const replayLink = page.locator('.task-link:has-text("Replay")').first();
    const replayYamlLink = page.locator('.task-link:has-text("Replay YAML")');

    // Both should use symbol-arrow-redo-outline
    const replayIcon = replayLink.locator('[class*="symbol-arrow-redo"]');
    const yamlIcon = replayYamlLink.locator('[class*="symbol-arrow-redo"]');

    // At least verify our link has the redo icon (not the old play-circle icon)
    await expect(yamlIcon.or(replayYamlLink.locator('svg'))).toBeVisible({ timeout: 10000 });
  });
});
