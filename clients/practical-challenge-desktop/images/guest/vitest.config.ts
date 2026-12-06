import { defineConfig } from 'vitest/config';
import { fileURLToPath } from 'node:url';

export default defineConfig({
  root: fileURLToPath(new URL('./', import.meta.url)),
  resolve: {
    alias: {
      '@tpi/contracts': fileURLToPath(
        new URL('../../packages/contracts/src/index.ts', import.meta.url),
      ),
      '@tpi/core': fileURLToPath(new URL('../../packages/core/src/index.ts', import.meta.url)),
    },
  },
  test: {
    include: [
      'agent/src/egress-relay.test.mjs',
      'agent/src/egress-relay.e2e.test.mjs',
      'agent/src/exec-dispatcher.test.mjs',
      'agent/src/fs-commands.test.mjs',
      'agent/src/git-commands.test.mjs',
      'agent/src/guest-agent.test.mjs',
      'agent/src/node-runner.test.mjs',
      'agent/src/pty-evidence.test.mjs',
      'agent/src/port-mux.test.mjs',
      'agent/src/runner-env.test.mjs',
      'agent/src/sandbox-profile.test.mjs',
      'agent/src/stack-layer.test.mjs',
      'agent/src/tpi-fsd.test.mjs',
      'build/check-layer-parity.test.mjs',
      'build/sign-image.test.mjs',
      'build/stack-layer.test.mjs',
      'build/validate-layer-inputs.test.mjs',
    ],
    environment: 'node',
  },
});
