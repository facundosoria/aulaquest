import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  NAME_IN_USE_ERROR,
  NAME_IN_USE_MESSAGE,
  SANDBOX_REMEDIATION,
  DISPLAY_REMEDIATION,
  buildRunCommand,
  runCommandArgs,
} from '@tpi/core';

const contract = readFileSync(
  fileURLToPath(new URL('../../../../docs/run-command-contract.md', import.meta.url)),
  'utf8',
);

const EXAMPLE = {
  imageRef: `registro.example.invalid/aulaquest/tpi-desktop@sha256:${'0123456789abcdef'.repeat(4)}`,
  pairingCode: '7KQX-M2XP',
  allowedImageRepositories: ['registro.example.invalid/aulaquest/tpi-desktop'],
};

describe('docs/run-command-contract.md (the web team contract, C6)', () => {
  it.each(['powershell', 'cmd', 'bash'] as const)(
    'prints exactly what the builder produces for %s',
    (shell) => {
      const built = buildRunCommand(EXAMPLE, shell);
      expect(built.ok).toBe(true);
      if (built.ok) expect(contract).toContain(built.value.multiLine);
    },
  );

  it('lists every validation message the page may have to show', () => {
    for (const input of [
      { ...EXAMPLE, pairingCode: 'x' },
      { ...EXAMPLE, imageRef: 'ghcr.io/x/y:1.0' },
      { ...EXAMPLE, imageRef: `GHCR/x@sha256:${'0'.repeat(64)}` },
      { ...EXAMPLE, imageRef: `evil.example.com/x@sha256:${'0'.repeat(64)}` },
      { ...EXAMPLE, volumeName: '-x' },
      { ...EXAMPLE, extraArgs: ['--privileged'] },
    ]) {
      const result = runCommandArgs(input);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(contract).toContain(result.error.code);
        expect(contract).toContain(result.error.message);
      }
    }
  });

  it('documents the console errors the student may paste back, with the texts the app prints', () => {
    expect(contract).toContain(NAME_IN_USE_ERROR);
    expect(contract).toContain(NAME_IN_USE_MESSAGE);
    expect(contract).toContain(SANDBOX_REMEDIATION);
    expect(contract).toContain(DISPLAY_REMEDIATION);
    for (const diagnosis of ['docker version', 'wsl --version', 'wsl --update']) {
      expect(contract).toContain(diagnosis);
    }
  });
});

import { inferKind } from '../../../../images/ide/runner/tpi-run-args.mjs';
describe('supported frontend shim commands', () => {
  it.each([
    [['npm', 'start'], 'RUN'],
    [['npm', 'run', 'start'], 'RUN'],
    [['npx', 'ng', 'serve'], 'RUN'],
    [['npx', '-y', 'ng', 'serve', '--port', '4201'], 'RUN'],
    [['npx', 'ng', 'build'], 'BUILD'],
    [['npx', 'ng', 'test'], 'BUILD'],
    [['npm', 'exec', 'ng', 'serve'], 'BUILD'],
    [['npx', 'vitest', 'run'], 'TEST'],
    [['npm', 'run', 'build'], 'BUILD'],
  ] as const)('classifies %j as %s', (argv, kind) => {
    expect(inferKind('node', argv)).toBe(kind);
  });
});
