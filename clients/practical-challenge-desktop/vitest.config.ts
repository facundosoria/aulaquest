import { fileURLToPath } from 'node:url';
import { configDefaults, defineConfig } from 'vitest/config';

const src = (p: string): string => fileURLToPath(new URL(p, import.meta.url));

export default defineConfig({
  resolve: {
    alias: {
      '@tpi/contracts': src('./packages/contracts/src/index.ts'),
      '@tpi/core/assessment-telemetry': src('./packages/core/src/assessment-telemetry.ts'),
      '@tpi/core': src('./packages/core/src/index.ts'),
      '@tpi/agent': src('./agent/src/index.ts'),
      '@tpi/guest-protocol': src('./images/guest/protocol/src/index.ts'),
      // The assistant extension imports `vscode`, which only exists inside the editor: tests get a fake.
      // (vscode-extension tests mock it themselves with `vi.mock`, which takes precedence.)
      vscode: src('./agent/assistant-extension/test-vscode.mjs'),
    },
  },
  test: {
    include: [
      'packages/*/src/**/*.test.ts',
      'apps/*/src/**/*.test.ts',
      'apps/desktop/scripts/**/*.test.ts',
      'agent/src/**/*.test.ts',
      'agent/tutor-extension/*.test.mjs',
      'agent/language-support-extension/*.test.mjs',
      'agent/assistant-extension/*.test.mjs',
      'agent/workbench-overlay/*.test.mjs',
      'images/ide/*.test.mjs',
      'agent/vscode-extension/*.test.mjs',
      // The mock server and its tests over localhost (no Docker needed).
      'mock-server/test/**/*.test.ts',
    ],
    // Integration tests need a Docker daemon: `npm run test:integration`.
    exclude: [...configDefaults.exclude, '**/*.integration.test.ts'],
    // A committed `.only` must never silently shrink the suite.
    forbidOnly: true,
    environment: 'node',
    coverage: {
      provider: 'v8',
      reporter: ['text-summary', 'text', 'lcov'],
      include: ['packages/*/src/**/*.ts', 'apps/*/src/**/*.ts', 'agent/src/**/*.ts'],
      exclude: [
        '**/*.test.ts',
        '**/index.ts',
        '**/ports/**',
        // Fakes shared by unit tests and the headless demo.
        '**/testing/**',
        // Electron entry points need a runtime; covered by future e2e tests.
        'apps/desktop/src/main/index.ts',
        'apps/desktop/src/main/ide-window.ts',
        'apps/desktop/src/preload/index.ts',
        'apps/desktop/src/renderer/**',
      ],
      thresholds: { lines: 80, statements: 80, functions: 80, branches: 70 },
    },
  },
});
