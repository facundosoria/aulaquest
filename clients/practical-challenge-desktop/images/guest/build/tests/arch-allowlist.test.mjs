import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

// Path relative to workspace root
const KERNEL_SPEC_PATH = join(process.cwd(), 'images/guest/kernel/kernel-spec.json');

/**
 * Allowed guest target architectures for microVM builds.
 * Strict fail-closed allowlist: only 64-bit microVM tiers (aarch64, x86_64).
 */
export const ALLOWED_ARCHITECTURES = Object.freeze(['aarch64', 'x86_64']);

export function validateArchitecture(arch) {
  if (typeof arch !== 'string' || !arch.trim()) {
    throw new Error('Architecture must be a non-empty string');
  }
  const normalized = arch.trim().toLowerCase();
  if (!ALLOWED_ARCHITECTURES.includes(normalized)) {
    throw new Error(
      `Unsupported or disallowed target architecture: "${arch}". Allowed: ${ALLOWED_ARCHITECTURES.join(', ')}`,
    );
  }
  return normalized;
}

test('guest build architecture allowlist accepts valid 64-bit architectures', () => {
  assert.equal(validateArchitecture('aarch64'), 'aarch64');
  assert.equal(validateArchitecture('x86_64'), 'x86_64');
  assert.equal(validateArchitecture(' AARCH64 '), 'aarch64');
  assert.equal(validateArchitecture('X86_64'), 'x86_64');
});

test('guest build architecture allowlist rejects 32-bit and unsupported architectures', () => {
  const disallowed = [
    'i386',
    'i686',
    'armv7l',
    'armhf',
    'riscv64',
    'mips',
    'ppc64le',
    's390x',
    'x86',
  ];
  for (const arch of disallowed) {
    assert.throws(
      () => validateArchitecture(arch),
      /Unsupported or disallowed target architecture/,
      `Should have rejected architecture: ${arch}`,
    );
  }
});

test('guest build architecture allowlist rejects invalid types and empty inputs', () => {
  assert.throws(() => validateArchitecture(''), /Architecture must be a non-empty string/);
  assert.throws(() => validateArchitecture('   '), /Architecture must be a non-empty string/);
  assert.throws(() => validateArchitecture(null), /Architecture must be a non-empty string/);
  assert.throws(() => validateArchitecture(undefined), /Architecture must be a non-empty string/);
  assert.throws(() => validateArchitecture(123), /Architecture must be a non-empty string/);
});

test('kernel-spec.json defines exact matching configs for all allowed architectures', () => {
  const rawSpec = readFileSync(KERNEL_SPEC_PATH, 'utf8');
  const spec = JSON.parse(rawSpec);

  assert.ok(spec.configs, 'kernel-spec.json must declare configs mapping');
  const specArchs = Object.keys(spec.configs).sort();
  const allowedSorted = [...ALLOWED_ARCHITECTURES].sort();

  assert.deepEqual(
    specArchs,
    allowedSorted,
    'kernel-spec.json architecture configs must strictly match ALLOWED_ARCHITECTURES',
  );

  for (const arch of ALLOWED_ARCHITECTURES) {
    const configName = spec.configs[arch];
    assert.ok(
      typeof configName === 'string' && configName.endsWith('.config'),
      `Config for ${arch} must be a .config file`,
    );
  }
});
