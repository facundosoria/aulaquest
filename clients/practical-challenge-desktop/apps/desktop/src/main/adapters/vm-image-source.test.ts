import { describe, expect, it } from 'vitest';
import type { Digest, Stack } from '@tpi/contracts';
import { PortError } from '@tpi/core';
import {
  createNullImageSource,
  createVmEnvironmentReportPayload,
  createVmGuestImageSource,
  createVmPlatformImageSources,
  formatVmEngineVersion,
  toIdeImageSource,
  toVmGuestImageView,
} from './vm-image-source';

import { loadExampleStack } from '../example-stack';

const VALID_DIGEST: Digest =
  'sha256:7f83b1657ff1fc53b92dc18148a1d65dfc2d4b1fa3d677284addd200126d9069';

const sampleStack: Stack = loadExampleStack();

describe('createVmGuestImageSource', () => {
  it('resolves valid guest image configuration', async () => {
    const source = createVmGuestImageSource({
      digest: VALID_DIGEST,
      sizeBytes: 1024 * 1024 * 500,
    });

    const resolved = await source.resolve();
    expect(resolved.digest).toBe(VALID_DIGEST);
    expect(resolved.reference).toBe(`tpi-guest-image@${VALID_DIGEST}`);
    expect(resolved.origin).toBe('registry');
    expect(resolved.sizeBytes).toBe(1024 * 1024 * 500);
  });

  it('allows custom reference and origin', async () => {
    const source = createVmGuestImageSource({
      digest: VALID_DIGEST,
      reference: `ghcr.io/tpi/guest@${VALID_DIGEST}`,
      origin: 'local-build',
    });

    const resolved = await source.resolve();
    expect(resolved.reference).toBe(`ghcr.io/tpi/guest@${VALID_DIGEST}`);
    expect(resolved.origin).toBe('local-build');
  });

  it('rejects invalid digest with PortError invalid-response', () => {
    expect(() =>
      createVmGuestImageSource({
        digest: 'not-a-sha256',
      }),
    ).toThrow(PortError);
  });
});

describe('createNullImageSource', () => {
  it('rejects resolution with PortError not-found', async () => {
    const nullSource = createNullImageSource('editor-gateway');
    await expect(nullSource.resolve()).rejects.toThrow(PortError);
  });
});

describe('createVmPlatformImageSources', () => {
  it('creates platform image sources with guest image for ide and null for others', async () => {
    const sources = createVmPlatformImageSources({
      digest: VALID_DIGEST,
    });

    const ideResolved = await sources.ide.resolve();
    expect(ideResolved.digest).toBe(VALID_DIGEST);

    await expect(sources.editorGateway.resolve()).rejects.toThrow(PortError);
    await expect(sources.egressProxy.resolve()).rejects.toThrow(PortError);
  });
});

describe('toIdeImageSource', () => {
  it('adapts image source to resolve string reference', async () => {
    const guestSource = createVmGuestImageSource({ digest: VALID_DIGEST });
    const ideSource = toIdeImageSource(guestSource);

    const ref = await ideSource.resolve();
    expect(ref).toBe(`tpi-guest-image@${VALID_DIGEST}`);
  });

  it('forwards cancel if present on source', () => {
    let cancelled = false;
    const mockSource = {
      resolve: () =>
        Promise.resolve({ reference: 'ref', digest: VALID_DIGEST, origin: 'registry' as const }),
      cancel: () => {
        cancelled = true;
      },
    };

    const ideSource = toIdeImageSource(mockSource);
    ideSource.cancel?.();
    expect(cancelled).toBe(true);
  });
});

describe('toVmGuestImageView', () => {
  it('converts resolved image to VmGuestImageView schema', async () => {
    const guestSource = createVmGuestImageSource({
      digest: VALID_DIGEST,
      sizeBytes: 12345,
    });
    const resolved = await guestSource.resolve();

    const view = toVmGuestImageView(resolved, true);
    expect(view.digest).toBe(VALID_DIGEST);
    expect(view.present).toBe(true);
    expect(view.sizeBytes).toBe(12345);
    expect(view.ref).toBe(`tpi-guest-image@${VALID_DIGEST}`);
  });
});

describe('VM Engine & Digest Reporting', () => {
  it('formats VM engine version with and without hypervisor details', () => {
    expect(formatVmEngineVersion('qemu', '9.0.0', 'microvm-kvm')).toBe('qemu-9.0.0 (microvm-kvm)');
    expect(formatVmEngineVersion('libkrun', '1.9.0')).toBe('libkrun-1.9.0');
  });

  it('builds a valid VmEnvironmentReportPayload for CON-101 / DSK-041', () => {
    const payload = createVmEnvironmentReportPayload({
      appVersion: '0.1.0-beta.1',
      os: 'linux-x64',
      vmEngine: 'qemu',
      vmEngineVersion: '9.0.0',
      hypervisorDetail: 'microvm-kvm',
      guestImageDigest: VALID_DIGEST,
      stack: sampleStack,
    });

    expect(payload.appVersion).toBe('0.1.0-beta.1');
    expect(payload.os).toBe('linux-x64');
    expect(payload.dockerVersion).toBe('qemu-9.0.0 (microvm-kvm)');
    expect(payload.ideImageDigest).toBe(VALID_DIGEST);
    expect(payload.toolchainImageDigests.length).toBeGreaterThan(0);
    expect(payload.stackHash).toMatch(/^[0-9a-f]{64}$/);
  });

  it('rejects invalid guest rootfs digest in reporting', () => {
    expect(() =>
      createVmEnvironmentReportPayload({
        appVersion: '0.1.0-beta.1',
        os: 'linux-x64',
        vmEngine: 'qemu',
        vmEngineVersion: '9.0.0',
        guestImageDigest: 'invalid-digest',
        stack: sampleStack,
      }),
    ).toThrow(TypeError);
  });

  it('rejects unpinned toolchain image in stack', () => {
    const firstToolchain = sampleStack.toolchains[0];
    if (!firstToolchain) throw new Error('sample stack has no toolchains');
    const unpinnedStack: Stack = {
      ...sampleStack,
      toolchains: [{ ...firstToolchain, image: 'ghcr.io/tpi/maven:latest' }],
    };

    expect(() =>
      createVmEnvironmentReportPayload({
        appVersion: '0.1.0-beta.1',
        os: 'linux-x64',
        vmEngine: 'qemu',
        vmEngineVersion: '9.0.0',
        guestImageDigest: VALID_DIGEST,
        stack: unpinnedStack,
      }),
    ).toThrow(TypeError);
  });
});
