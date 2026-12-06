import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: { include: ['visible/**/*.{test,spec}.js', 'tests/hidden/**/*.{test,spec}.js'] },
});
