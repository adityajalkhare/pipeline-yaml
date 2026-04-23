import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  timeout: 120_000,
  retries: 0,
  use: {
    baseURL: 'http://localhost:8080/jenkins',
    httpCredentials: { username: 'admin', password: 'admin' },
    screenshot: 'on',
    trace: 'retain-on-failure',
    headless: true,
  },
  projects: [
    { name: 'chromium' },
  ],
});
