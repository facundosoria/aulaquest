import { defineConfig, devices } from '@playwright/test';

const baseURL = process.env['E2E_BASE_URL'] ?? 'http://127.0.0.1:4200';
const authMockURL = process.env['E2E_AUTH_MOCK_URL'] ?? 'http://127.0.0.1:8001';
const channel = process.env['E2E_BROWSER_CHANNEL'];
const devServerPort = new URL(baseURL).port || '4200';

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  use: {
    ...devices['Desktop Chrome'],
    ...(channel ? { channel } : {}),
    // The specs assert the Spanish copy; the app boots in the browser's language when supported.
    locale: 'es-AR',
    baseURL,
    trace: 'retain-on-failure',
  },
  webServer: [
    {
      command: 'npm run mock:auth',
      url: `${authMockURL}/api/users/me`,
      timeout: 30_000,
      reuseExistingServer: true,
    },
    {
      command: `npm run dev -- --port ${devServerPort} --host 127.0.0.1 --open=false`,
      url: baseURL,
      timeout: 300_000,
      reuseExistingServer: true,
    },
  ],
});
