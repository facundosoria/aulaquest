import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { parseStack } from '@tpi/contracts';
import {
  createStackDiskResolver,
  createStackLayerClient,
  stackImageDigests,
} from './stack-disk-resolver';
import { StackLayerError } from './stack-layer-client';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const stack = parseStack({
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'maven',
      image: `maven@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST'],
      limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 64 },
    },
  ],
  network: { egress: 'ALLOWLIST', hosts: [] },
});
if (!stack.ok) throw new Error('fixture stack must be valid');
const manifest = {
  schema: 1,
  layer: { sha256: 'b'.repeat(64), size: 3 },
  images: [DIGEST],
} as never;

describe('stack disk resolver', () => {
  it('lists the digests the session stack requires', () => {
    expect(stackImageDigests(stack.value)).toEqual([DIGEST]);
  });

  it('downloads and verifies the layer the gateway serves', async () => {
    const client = {
      fetchManifest: vi.fn().mockResolvedValue(manifest),
      ensureLayer: vi.fn().mockResolvedValue('/data/vm/stack-layers/b.squashfs'),
    };
    const resolve = createStackDiskResolver({ client, arch: 'aarch64', stack: () => stack.value });

    await expect(resolve('session-1')).resolves.toEqual([
      { family: 'maven', path: '/data/vm/stack-layers/b.squashfs', isV1: true },
    ]);
    expect(client.fetchManifest).toHaveBeenCalledWith('session-1', 'aarch64');
    expect(client.ensureLayer).toHaveBeenCalledWith('session-1', manifest, [DIGEST]);
  });

  it('boots without a layer when the gateway serves none (404) and warns', async () => {
    const onWarning = vi.fn();
    const client = {
      fetchManifest: vi
        .fn()
        .mockRejectedValue(
          new StackLayerError('http_error', 'Manifest request failed with HTTP 404 Not Found'),
        ),
      ensureLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      onWarning,
    });

    await expect(resolve('session-1')).resolves.toBeUndefined();
    expect(client.ensureLayer).not.toHaveBeenCalled();
    expect(onWarning).toHaveBeenCalledOnce();
  });

  it('fails closed on a signature or integrity error', async () => {
    const client = {
      fetchManifest: vi
        .fn()
        .mockRejectedValue(new StackLayerError('signature_invalid', 'bad signature')),
      ensureLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({ client, arch: 'aarch64', stack: () => stack.value });

    await expect(resolve('session-1')).rejects.toMatchObject({ code: 'signature_invalid' });
  });
});

describe('stack disk resolver with a local development layer', () => {
  const dirs: string[] = [];
  afterEach(() => {
    for (const dir of dirs.splice(0)) rmSync(dir, { recursive: true, force: true });
  });

  function localLayer(): { manifestPath: string; layerPath: string } {
    const dir = mkdtempSync(join(tmpdir(), 'tpi-local-layer-'));
    dirs.push(dir);
    const manifestPath = join(dir, 'manifest.json');
    writeFileSync(manifestPath, JSON.stringify({ any: 'raw manifest' }));
    return { manifestPath, layerPath: join(dir, 'stack.squashfs') };
  }

  const notServed = () =>
    vi
      .fn()
      .mockRejectedValue(
        new StackLayerError('http_error', 'Manifest request failed with HTTP 404 Not Found'),
      );

  it('uses the local layer when the gateway serves none, after verifying it', async () => {
    const onWarning = vi.fn();
    const local = localLayer();
    const client = {
      fetchManifest: notServed(),
      ensureLayer: vi.fn(),
      verifyAndParseManifest: vi.fn().mockReturnValue(manifest),
      verifyExistingLayer: vi.fn().mockResolvedValue(true),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: local,
      onWarning,
    });

    await expect(resolve('session-1')).resolves.toEqual([
      { family: 'maven', path: local.layerPath, isV1: true },
    ]);
    expect(client.verifyAndParseManifest).toHaveBeenCalledWith({ any: 'raw manifest' }, 'aarch64');
    expect(client.verifyExistingLayer).toHaveBeenCalledWith(local.layerPath, 'b'.repeat(64), 3);
    expect(client.ensureLayer).not.toHaveBeenCalled();
    expect(onWarning).toHaveBeenCalledWith(expect.stringContaining('local development layer'));
  });

  it('prefers the layer the gateway serves over the local one', async () => {
    const client = {
      fetchManifest: vi.fn().mockResolvedValue(manifest),
      ensureLayer: vi.fn().mockResolvedValue('/data/vm/stack-layers/b.squashfs'),
      verifyAndParseManifest: vi.fn(),
      verifyExistingLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: localLayer(),
    });

    await expect(resolve('session-1')).resolves.toEqual([
      { family: 'maven', path: '/data/vm/stack-layers/b.squashfs', isV1: true },
    ]);
    expect(client.verifyAndParseManifest).not.toHaveBeenCalled();
  });

  it('fails closed when the local layer does not match its signed manifest', async () => {
    const client = {
      fetchManifest: notServed(),
      ensureLayer: vi.fn(),
      verifyAndParseManifest: vi.fn().mockReturnValue(manifest),
      verifyExistingLayer: vi.fn().mockResolvedValue(false),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: localLayer(),
    });

    await expect(resolve('session-1')).rejects.toMatchObject({ code: 'integrity_mismatch' });
  });

  it('fails closed when the signed manifest does not list the image the stack requires', async () => {
    const other = { ...(manifest as object), images: [`sha256:${'c'.repeat(64)}`] } as never;
    const client = {
      fetchManifest: notServed(),
      ensureLayer: vi.fn(),
      verifyAndParseManifest: vi.fn().mockReturnValue(other),
      verifyExistingLayer: vi.fn().mockResolvedValue(true),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: localLayer(),
    });

    await expect(resolve('session-1')).rejects.toMatchObject({ code: 'digest_missing' });
    expect(client.verifyExistingLayer).not.toHaveBeenCalled();
  });

  it('fails closed when the signature is invalid', async () => {
    const client = {
      fetchManifest: notServed(),
      ensureLayer: vi.fn(),
      verifyAndParseManifest: vi.fn().mockImplementation(() => {
        throw new StackLayerError(
          'signature_invalid',
          'Manifest Ed25519 signature verification failed',
        );
      }),
      verifyExistingLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: localLayer(),
    });

    await expect(resolve('session-1')).rejects.toMatchObject({ code: 'signature_invalid' });
  });

  it('fails closed when the local manifest cannot be read', async () => {
    const client = {
      fetchManifest: notServed(),
      ensureLayer: vi.fn(),
      verifyAndParseManifest: vi.fn(),
      verifyExistingLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
      localLayer: {
        manifestPath: '/nonexistent/manifest.json',
        layerPath: '/nonexistent/stack.squashfs',
      },
    });

    await expect(resolve('session-1')).rejects.toMatchObject({ code: 'io_error' });
  });

  it('downloads, verifies and returns ordered list of multi-layer disks (maven, node)', async () => {
    const client = {
      fetchManifests: vi.fn().mockResolvedValue([
        {
          family: 'maven',
          manifest: { schemaVersion: 2, layer: { sha256: 'b'.repeat(64), size: 10 } },
        },
        {
          family: 'node',
          manifest: { schemaVersion: 2, layer: { sha256: 'c'.repeat(64), size: 20 } },
        },
      ]),
      ensureLayers: vi.fn().mockResolvedValue([
        { family: 'maven', path: '/data/vm/stack-layers/b.squashfs' },
        { family: 'node', path: '/data/vm/stack-layers/c.squashfs' },
      ]),
      fetchManifest: vi.fn(),
      ensureLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => stack.value,
    });

    const result = await resolve('session-1');
    expect(result).toEqual([
      { family: 'maven', path: '/data/vm/stack-layers/b.squashfs' },
      { family: 'node', path: '/data/vm/stack-layers/c.squashfs' },
    ]);
    expect(client.fetchManifests).toHaveBeenCalledWith('session-1', 'aarch64');
  });
});

describe('stack disk resolver: the session stack, never a default one', () => {
  const OTHER_DIGEST = `sha256:${'c'.repeat(64)}`;
  /** A stack with a different image than the fixture: its digest must reach the client, not the default. */
  const nodeStack = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'node',
        image: `node@${OTHER_DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'TEST', 'RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 64 },
      },
    ],
    network: { egress: 'NONE', hosts: [] },
  });
  if (!nodeStack.ok) throw new Error('fixture stack must be valid');

  it('resolves the layer of each session against the stack of that session', async () => {
    const client = {
      fetchManifest: vi.fn().mockResolvedValue(manifest),
      ensureLayer: vi.fn().mockResolvedValue('/data/vm/stack-layers/b.squashfs'),
    };
    const sessionStacks = new Map([
      ['session-maven', stack.value],
      ['session-node', nodeStack.value],
    ]);
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: (sessionId) => sessionStacks.get(sessionId),
    });

    await resolve('session-node');

    expect(client.ensureLayer).toHaveBeenCalledWith('session-node', manifest, [OTHER_DIGEST]);
  });

  it('fails closed without any request when the session stack is not known', async () => {
    const client = {
      fetchManifest: vi.fn(),
      ensureLayer: vi.fn(),
    };
    const resolve = createStackDiskResolver({
      client,
      arch: 'aarch64',
      stack: () => undefined,
    });

    await expect(resolve('session-unknown')).rejects.toMatchObject({
      code: 'no_session_stack',
    });
    expect(client.fetchManifest).not.toHaveBeenCalled();
    expect(client.ensureLayer).not.toHaveBeenCalled();
  });

  it('verifies a local development layer against the session stack digests', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'stack-local-'));
    const manifestPath = join(dir, 'manifest.json');
    const layerPath = join(dir, 'stack.squashfs');
    writeFileSync(manifestPath, JSON.stringify(manifest));
    writeFileSync(layerPath, 'abc');
    try {
      const client = {
        fetchManifest: vi
          .fn()
          .mockRejectedValue(
            new StackLayerError('http_error', 'Manifest request failed with HTTP 404 Not Found'),
          ),
        ensureLayer: vi.fn(),
        verifyAndParseManifest: vi.fn().mockReturnValue(manifest),
        verifyExistingLayer: vi.fn().mockResolvedValue(true),
      };
      const resolve = createStackDiskResolver({
        client,
        arch: 'aarch64',
        stack: () => nodeStack.value,
        localLayer: { manifestPath, layerPath },
      });

      // The local manifest lists only the fixture image: the node session stack needs another one.
      await expect(resolve('session-node')).rejects.toMatchObject({ code: 'digest_missing' });
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });
});

describe('stack disk resolver local layer checks', () => {
  function localFixture(manifestBody: unknown): {
    dir: string;
    manifestPath: string;
    layerPath: string;
  } {
    const dir = mkdtempSync(join(tmpdir(), 'stack-local-branch-'));
    const manifestPath = join(dir, 'manifest.json');
    const layerPath = join(dir, 'stack.squashfs');
    writeFileSync(manifestPath, JSON.stringify(manifestBody));
    writeFileSync(layerPath, 'abc');
    return { dir, manifestPath, layerPath };
  }

  const missing = {
    fetchManifest: vi
      .fn()
      .mockRejectedValue(
        new StackLayerError('http_error', 'Manifest request failed with HTTP 404 Not Found'),
      ),
    ensureLayer: vi.fn(),
  };

  it('refuses a local layer when the client cannot verify manifests', async () => {
    const { dir, manifestPath, layerPath } = localFixture(manifest);
    try {
      const resolve = createStackDiskResolver({
        client: missing,
        arch: 'aarch64',
        stack: () => stack.value,
        localLayer: { manifestPath, layerPath },
      });
      await expect(resolve('session-maven')).rejects.toMatchObject({ code: 'invalid_manifest' });
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('accepts a local manifest whose toolchain image is the session stack image', async () => {
    const toolchainManifest = {
      schema: 2,
      layer: { sha256: 'b'.repeat(64), size: 3 },
      toolchainImage: `maven@${DIGEST}`,
    };
    const { dir, manifestPath, layerPath } = localFixture(toolchainManifest);
    try {
      const client = {
        ...missing,
        verifyAndParseManifest: vi.fn().mockReturnValue(toolchainManifest),
        verifyExistingLayer: vi.fn().mockResolvedValue(true),
      };
      const resolve = createStackDiskResolver({
        client,
        arch: 'aarch64',
        stack: () => stack.value,
        localLayer: { manifestPath, layerPath },
      });
      await expect(resolve('session-maven')).resolves.toEqual(expect.any(Array));
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('refuses a local manifest whose toolchain image is not the session stack image', async () => {
    const other = `maven@sha256:${'c'.repeat(64)}`;
    const toolchainManifest = { schema: 2, toolchainImage: other };
    const { dir, manifestPath, layerPath } = localFixture(toolchainManifest);
    try {
      const client = {
        ...missing,
        verifyAndParseManifest: vi.fn().mockReturnValue(toolchainManifest),
        verifyExistingLayer: vi.fn().mockResolvedValue(true),
      };
      const resolve = createStackDiskResolver({
        client,
        arch: 'aarch64',
        stack: () => stack.value,
        localLayer: { manifestPath, layerPath },
      });
      await expect(resolve('session-maven')).rejects.toMatchObject({ code: 'digest_missing' });
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('builds the client even when the development public key file cannot be read', () => {
    const client = createStackLayerClient({
      gatewayOrigin: 'http://127.0.0.1:1',
      appDataDir: tmpdir(),
      tokenProvider: () => Promise.resolve('token'),
      packaged: false,
      publicKeys: {},
      contractVersion: '1',
      devPublicKeyPath: join(tmpdir(), 'no-such-key-file.pem'),
    });
    expect(client).toBeDefined();
  });
});
