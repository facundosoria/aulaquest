import test from 'node:test';
import assert from 'node:assert/strict';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { mkdirSync, rmSync } from 'node:fs';
import { runStackImage, getHostVerificationDeclaration } from './oci-runner.mjs';
import { computeSha256 } from './digest-verifier.mjs';
import { PolicyViolationError } from './landlock-policy.mjs';

test('getHostVerificationDeclaration declares platform capabilities and unavailable host features', () => {
  const decl = getHostVerificationDeclaration();
  assert(typeof decl.hostPlatform === 'string');
  assert(Array.isArray(decl.unavailableHostVerification));
  assert(typeof decl.doublesActive === 'boolean');
  if (process.platform !== 'linux') {
    assert.equal(decl.isNativeSupported, false);
    assert.equal(decl.doublesActive, true);
    assert(decl.unavailableHostVerification.includes('landlock-lsm'));
    assert(decl.unavailableHostVerification.includes('cgroups-v2-unified'));
    assert(decl.unavailableHostVerification.includes('crun-binary'));
  }
});

test('runStackImage executes unprivileged command and streams output in safe double', async () => {
  const workspace = join(tmpdir(), `tpi-test-ws-${Date.now()}`);
  mkdirSync(workspace, { recursive: true });

  try {
    const validDigest = 'sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';
    const outputs = [];

    const result = await runStackImage({
      image: `ghcr.io/tpi/maven@${validDigest}`,
      command: [
        process.execPath,
        '-e',
        'console.log("hello toolchain"); console.error("warning info")',
      ],
      workspacePath: workspace,
      limits: { cpus: 1, memoryMb: 256, pids: 30, timeoutSec: 10 },
      forceDouble: true,
      onOutput: (chunk) => outputs.push(chunk),
    });

    assert.equal(result.exitCode, 0);
    assert.equal(result.imageDigest, validDigest);
    assert.equal(result.imageRepository, 'ghcr.io/tpi/maven');
    assert.equal(result.timedOut, false);
    assert(outputs.some((o) => o.stream === 'stdout' && o.data.includes('hello toolchain')));
    assert(outputs.some((o) => o.stream === 'stderr' && o.data.includes('warning info')));
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test('runStackImage enforces layer digest verification and rejects tampered layers', async () => {
  const workspace = join(tmpdir(), `tpi-test-ws-tamper-${Date.now()}`);
  mkdirSync(workspace, { recursive: true });

  try {
    const cleanContent = 'unpacked layer data';
    const expectedDigest = computeSha256(cleanContent);
    const tamperedContent = 'tampered malicious layer data';

    await assert.rejects(
      () =>
        runStackImage({
          image: `ghcr.io/tpi/maven@${expectedDigest}`,
          layerContent: tamperedContent, // tampered layer
          command: [process.execPath, '-e', 'process.exit(0)'],
          workspacePath: workspace,
          limits: { cpus: 1, memoryMb: 256, pids: 30 },
          forceDouble: true,
        }),
      (err) => {
        assert.equal(err.code, 'IMAGE_DIGEST_MISMATCH');
        return true;
      },
    );
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test('runStackImage rejects policy violations before starting execution', async () => {
  const workspace = join(tmpdir(), `tpi-test-ws-policy-${Date.now()}`);
  mkdirSync(workspace, { recursive: true });

  const validDigest = 'sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';

  try {
    // 1. Rejects network enablement (guest has no NIC)
    await assert.rejects(
      () =>
        runStackImage({
          image: `ghcr.io/tpi/maven@${validDigest}`,
          command: [process.execPath, '-e', 'process.exit(0)'],
          workspacePath: workspace,
          allowNetwork: true,
          limits: { cpus: 1, memoryMb: 256, pids: 30 },
          forceDouble: true,
        }),
      (err) => err instanceof PolicyViolationError && err.code === 'NETWORK_NOT_PERMITTED',
    );

    // 2. Rejects secret keys in env
    await assert.rejects(
      () =>
        runStackImage({
          image: `ghcr.io/tpi/maven@${validDigest}`,
          command: [process.execPath, '-e', 'process.exit(0)'],
          workspacePath: workspace,
          env: { API_SECRET_KEY: '12345' },
          limits: { cpus: 1, memoryMb: 256, pids: 30 },
          forceDouble: true,
        }),
      (err) => err instanceof PolicyViolationError && err.code === 'SECRET_IN_ENV',
    );

    // 3. Rejects root execution
    await assert.rejects(
      () =>
        runStackImage({
          image: `ghcr.io/tpi/maven@${validDigest}`,
          command: [process.execPath, '-e', 'process.exit(0)'],
          workspacePath: workspace,
          uid: 0,
          limits: { cpus: 1, memoryMb: 256, pids: 30 },
          forceDouble: true,
        }),
      (err) => err instanceof PolicyViolationError && err.code === 'PRIVILEGED_EXECUTION_DENIED',
    );
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});

test('runStackImage terminates hanging commands upon timeout expiration with exit code 124', async () => {
  const workspace = join(tmpdir(), `tpi-test-ws-timeout-${Date.now()}`);
  mkdirSync(workspace, { recursive: true });

  const validDigest = 'sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855';

  try {
    const start = Date.now();
    const result = await runStackImage({
      image: `ghcr.io/tpi/maven@${validDigest}`,
      command: [process.execPath, '-e', 'setInterval(() => {}, 1000)'],
      workspacePath: workspace,
      limits: { cpus: 1, memoryMb: 256, pids: 30, timeoutSec: 1 },
      forceDouble: true,
    });
    const elapsed = Date.now() - start;

    assert.equal(result.exitCode, 124);
    assert.equal(result.timedOut, true);
    assert(elapsed >= 1000, `Execution should wait for timeout, took ${elapsed}ms`);
  } finally {
    rmSync(workspace, { recursive: true, force: true });
  }
});
