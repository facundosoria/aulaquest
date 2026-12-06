import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

const src = (p: string): string => fileURLToPath(new URL(p, import.meta.url));

/**
 * Integration tests run against a REAL Docker daemon and skip cleanly when none is reachable.
 * CI has no daemon, so this suite is not part of `npm run verify`.
 */
export default defineConfig({
  resolve: {
    alias: {
      '@tpi/contracts': src('./packages/contracts/src/index.ts'),
      '@tpi/core/assessment-telemetry': src('./packages/core/src/assessment-telemetry.ts'),
      '@tpi/core': src('./packages/core/src/index.ts'),
      '@tpi/agent': src('./agent/src/index.ts'),
      '@tpi/guest-protocol': src('./images/guest/protocol/src/index.ts'),
    },
  },
  test: {
    include: ['packages/*/src/**/*.integration.test.ts', 'apps/*/src/**/*.integration.test.ts'],
    environment: 'node',
    // A committed `.only` must never silently shrink the suite.
    forbidOnly: true,
    // Rebuilds the dev images so a test never runs against a stale one.
    globalSetup: ['./vitest.integration-setup.config.js'],
    fileParallelism: false,
    testTimeout: 120_000,
    hookTimeout: 120_000,
  },
});
