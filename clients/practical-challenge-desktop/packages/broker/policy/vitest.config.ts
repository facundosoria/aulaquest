import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

const src = (p: string): string => fileURLToPath(new URL(p, import.meta.url));

export default defineConfig({
  root: src('./'),
  resolve: {
    alias: {
      '@tpi/contracts': src('../../../packages/contracts/src/index.ts'),
    },
  },
  test: {
    include: ['**/*.test.ts'],
    environment: 'node',
  },
});
