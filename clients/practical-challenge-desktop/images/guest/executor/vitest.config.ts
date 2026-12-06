import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

const src = (p: string): string => fileURLToPath(new URL(p, import.meta.url));

export default defineConfig({
  root: src('./'),
  resolve: {
    alias: {
      '@tpi/contracts': src('../../../packages/contracts/src/index.ts'),
      '@tpi/fake-guest': src('../../../tools/fake-guest/src/index.ts'),
      '@tpi/guest-protocol': src('../protocol/src/index.ts'),
    },
  },
  test: {
    include: ['src/**/*.test.ts'],
    environment: 'node',
  },
});
