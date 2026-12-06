import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

const src = (p: string): string => fileURLToPath(new URL(p, import.meta.url));

export default defineConfig({
  resolve: {
    alias: {
      '@tpi/contracts': src('../../packages/contracts/src/index.ts'),
      '@tpi/core': src('../../packages/core/src/index.ts'),
    },
  },
  test: {
    include: ['launcher/macos/**/*.test.ts'],
    environment: 'node',
  },
});
