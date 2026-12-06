/* eslint-disable @typescript-eslint/no-unsafe-assignment -- vitest asymmetric matchers are typed any */
import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest';
import { generateKeyPairSync, sign, createHash } from 'node:crypto';
import { mkdtempSync, rmSync, writeFileSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { canonicalizeJcs } from '@tpi/contracts';
import {
  DEFAULT_MAX_LAYER_BYTES,
  StackLayerClient,
  type StackManifestV1,
  type StackManifestV2,
  type SignedStackManifestV1,
  type SignedStackManifestV2,
} from './stack-layer-client';

describe('StackLayerClient', () => {
  const devKey = generateKeyPairSync('ed25519');
  const devPublicKeyPem = devKey.publicKey.export({ type: 'spki', format: 'pem' });
  const prodKey = generateKeyPairSync('ed25519');
  const prodPublicKeyPem = prodKey.publicKey.export({ type: 'spki', format: 'pem' });

  let tempDir: string;

  beforeEach(() => {
    tempDir = mkdtempSync(join(tmpdir(), 'stack-layer-test-'));
  });

  afterEach(() => {
    try {
      rmSync(tempDir, { recursive: true, force: true });
    } catch {
      // ignore
    }
  });

  function createSignedManifest(
    data: Partial<StackManifestV1> = {},
    keyId = 'prod-key-1',
    privateKey = prodKey.privateKey,
  ): SignedStackManifestV1 {
    const raw: Omit<SignedStackManifestV1, 'signature'> = {
      schema: 1,
      stackId: 'test-stack',
      version: '1.0.0',
      arch: 'aarch64',
      layer: {
        sha256: 'a'.repeat(64),
        size: 1024,
      },
      images: ['sha256:' + 'b'.repeat(64)],
      keyId,
      ...data,
    };
    const jcs = canonicalizeJcs(raw);
    const signature = sign(null, Buffer.from(jcs, 'utf8'), privateKey).toString('base64');
    return {
      ...raw,
      signature,
    };
  }

  describe('fetchManifest (DSK-046)', () => {
    it('successfully fetches and verifies a production-signed manifest', async () => {
      const signed = createSignedManifest();
      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(signed)),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });

      const manifest = await client.fetchManifest('sess-1', 'aarch64');
      expect(manifest.stackId).toBe('test-stack');
      expect(manifest.layer.sha256).toBe('a'.repeat(64));
      expect(mockFetch).toHaveBeenCalledWith(
        'https://gateway.example.com/api/practical-challenge/assessment/sessions/sess-1/stack-layer/manifest?arch=aarch64',
        expect.objectContaining({
          headers: expect.objectContaining({
            Authorization: 'Bearer test-token',
          }),
        }),
      );
    });

    it('sends the assessment contract version the backend requires on session routes', async () => {
      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(createSignedManifest())),
      });
      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        contractVersion: '1.0.0',
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });

      await client.fetchManifest('sess-1', 'aarch64');

      expect(mockFetch).toHaveBeenCalledWith(
        expect.any(String),
        expect.objectContaining({
          headers: expect.objectContaining({ 'X-Assessment-Contract': '1.0.0' }),
        }),
      );
    });

    it('rejects dev-only key in production packaged builds (DSK-045)', async () => {
      const signed = createSignedManifest({ keyId: 'dev-only' }, 'dev-only', devKey.privateKey);
      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(signed)),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'dev-only': devPublicKeyPem },
        devPublicKey: devPublicKeyPem,
        packaged: true,
      });

      await expect(client.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(
        /Development guest image keys are not accepted in packaged builds/i,
      );
    });

    it('accepts dev-only key in development builds with devPublicKey', async () => {
      const signed = createSignedManifest({ keyId: 'dev-only' }, 'dev-only', devKey.privateKey);
      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(signed)),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        devPublicKey: devPublicKeyPem,
        packaged: false,
      });

      const manifest = await client.fetchManifest('sess-1', 'aarch64');
      expect(manifest.keyId).toBe('dev-only');
    });

    it('rejects invalid signature or tampered content', async () => {
      const signed = createSignedManifest();
      // Tamper content
      const tampered = { ...signed, version: '2.0.0' };
      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(tampered)),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });

      await expect(client.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(
        /signature verification failed/i,
      );
    });

    it('rejects unknown schema or arch mismatch or size above cap', async () => {
      const wrongSchema = createSignedManifest({ schema: 2 as unknown as 1 });
      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn().mockResolvedValue({
          ok: true,
          status: 200,
          text: () => Promise.resolve(JSON.stringify(wrongSchema)),
        }),
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });
      await expect(client.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(/schema/i);

      const archMismatch = createSignedManifest({ arch: 'x86_64' });
      const client2 = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn().mockResolvedValue({
          ok: true,
          status: 200,
          text: () => Promise.resolve(JSON.stringify(archMismatch)),
        }),
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });
      await expect(client2.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(/arch/i);

      const oversized = createSignedManifest({
        layer: { sha256: 'a'.repeat(64), size: DEFAULT_MAX_LAYER_BYTES + 1 },
      });
      const client3 = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn().mockResolvedValue({
          ok: true,
          status: 200,
          text: () => Promise.resolve(JSON.stringify(oversized)),
        }),
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
        packaged: true,
      });
      await expect(client3.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(
        /size.*cap|exceeds/i,
      );
    });

    it('handles HTTP 404 or errors gracefully', async () => {
      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn().mockResolvedValue({
          ok: false,
          status: 404,
          statusText: 'Not Found',
          text: () => Promise.resolve(''),
        }),
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });
      await expect(client.fetchManifest('sess-1', 'aarch64')).rejects.toThrow(/404/);
    });
  });

  describe('ensureLayer & cache (DSK-046, DSK-047)', () => {
    function fakeStream(buffer: Buffer): ReadableStream<Uint8Array> {
      return new ReadableStream({
        start(controller) {
          controller.enqueue(new Uint8Array(buffer));
          controller.close();
        },
      });
    }

    it('rejects if any required image digest is missing from manifest (DSK-046)', async () => {
      const manifest = createSignedManifest({
        images: ['sha256:1111111111111111111111111111111111111111111111111111111111111111'],
      });
      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn(),
        tokenProvider: () => Promise.resolve('test-token'),
      });

      await expect(
        client.ensureLayer('sess-1', manifest, [
          'sha256:1111111111111111111111111111111111111111111111111111111111111111',
          'sha256:2222222222222222222222222222222222222222222222222222222222222222',
        ]),
      ).rejects.toThrow(/Required session stack image digest .* is not listed/);
    });

    it('downloads blob, verifies sha256 and size, renames to .squashfs (mode 0600)', async () => {
      const content = Buffer.from('hello-stack-layer-payload');
      const sha256 = createHash('sha256').update(content).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: content.length },
        images: ['sha256:img1'],
      });

      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        statusText: 'OK',
        body: fakeStream(content),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      const diskPath = await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(diskPath).toBe(join(tempDir, 'vm', 'stack-layers', `${sha256}.squashfs`));
      expect(existsSync(diskPath)).toBe(true);
      expect(readFileSync(diskPath).toString()).toBe('hello-stack-layer-payload');

      expect(mockFetch).toHaveBeenCalledWith(
        `https://gateway.example.com/api/practical-challenge/assessment/sessions/sess-1/stack-layer/blob/${sha256}`,
        expect.objectContaining({
          headers: expect.objectContaining({
            Authorization: 'Bearer test-token',
          }),
        }),
      );
    });

    it('re-verifies existing cache and skips download if already valid', async () => {
      const content = Buffer.from('cached-stack-layer-payload');
      const sha256 = createHash('sha256').update(content).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: content.length },
        images: ['sha256:img1'],
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: vi.fn(),
        tokenProvider: () => Promise.resolve('test-token'),
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      writeFileSync(join(layersDir, `${sha256}.squashfs`), content);

      const path = await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(path).toBe(join(layersDir, `${sha256}.squashfs`));
      // fetch was not called
    });

    it('deletes corrupted cache entry and re-downloads (DSK-047)', async () => {
      const content = Buffer.from('correct-payload');
      const sha256 = createHash('sha256').update(content).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: content.length },
        images: ['sha256:img1'],
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      // Write corrupted content
      writeFileSync(join(layersDir, `${sha256}.squashfs`), 'corrupted-data-with-diff-size');

      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        statusText: 'OK',
        body: fakeStream(content),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      const path = await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(path).toBe(join(layersDir, `${sha256}.squashfs`));
      expect(readFileSync(path).toString()).toBe('correct-payload');
      expect(mockFetch).toHaveBeenCalledTimes(1);
    });

    it('evicts layers not part of current manifest', async () => {
      const content = Buffer.from('current-layer');
      const sha256 = createHash('sha256').update(content).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: content.length },
        images: ['sha256:img1'],
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });

      // Old layer to evict
      const oldLayer = join(layersDir, `${'9'.repeat(64)}.squashfs`);
      writeFileSync(oldLayer, 'old-bytes');
      expect(existsSync(oldLayer)).toBe(true);

      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        statusText: 'OK',
        body: fakeStream(content),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(existsSync(oldLayer)).toBe(false);
    });

    it('supports Range resume when partial file exists', async () => {
      const content1 = Buffer.from('part1-');
      const content2 = Buffer.from('part2-payload');
      const fullContent = Buffer.concat([content1, content2]);
      const sha256 = createHash('sha256').update(fullContent).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: fullContent.length },
        images: ['sha256:img1'],
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      // Pre-seed partial file with content1
      const partialPath = join(layersDir, `${sha256}.partial`);
      writeFileSync(partialPath, content1);

      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 206,
        statusText: 'Partial Content',
        body: fakeStream(content2),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      const diskPath = await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(diskPath).toBe(join(layersDir, `${sha256}.squashfs`));
      expect(readFileSync(diskPath)).toEqual(fullContent);

      expect(mockFetch).toHaveBeenCalledWith(
        expect.stringContaining(`/stack-layer/blob/${sha256}`),
        expect.objectContaining({
          headers: expect.objectContaining({
            Range: `bytes=${content1.length}-`,
          }),
        }),
      );
    });

    it('resets partial download on 416 Range Not Satisfiable', async () => {
      const fullContent = Buffer.from('full-payload-here');
      const sha256 = createHash('sha256').update(fullContent).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: fullContent.length },
        images: ['sha256:img1'],
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      const partialPath = join(layersDir, `${sha256}.partial`);
      writeFileSync(partialPath, 'stale-corrupt-data');

      const mockFetch = vi
        .fn()
        .mockResolvedValueOnce({
          ok: false,
          status: 416,
          statusText: 'Range Not Satisfiable',
        })
        .mockResolvedValueOnce({
          ok: true,
          status: 200,
          statusText: 'OK',
          body: fakeStream(fullContent),
        });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      const diskPath = await client.ensureLayer('sess-1', manifest, ['sha256:img1']);
      expect(readFileSync(diskPath)).toEqual(fullContent);
      expect(mockFetch).toHaveBeenCalledTimes(2);
    });

    it('retries with backoff up to 5 times and fails closed on repeated failure', async () => {
      const fullContent = Buffer.from('payload');
      const sha256 = createHash('sha256').update(fullContent).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: fullContent.length },
        images: ['sha256:img1'],
      });

      const mockFetch = vi.fn().mockRejectedValue(new Error('Connection reset'));
      const mockSleep = vi.fn().mockResolvedValue(undefined);

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
        sleep: mockSleep,
      });

      await expect(client.ensureLayer('sess-1', manifest, ['sha256:img1'])).rejects.toThrow(
        /Layer download failed after 5 attempts/i,
      );
      expect(mockFetch).toHaveBeenCalledTimes(5);
      expect(mockSleep).toHaveBeenCalledTimes(4);
    });

    it('deletes file and fails closed if downloaded content sha256 mismatches manifest', async () => {
      const corruptContent = Buffer.from('corrupt-incoming-content');
      const sha256 = 'c'.repeat(64);
      const manifest = createSignedManifest({
        layer: { sha256, size: corruptContent.length },
        images: ['sha256:img1'],
      });

      const mockFetch = vi.fn().mockResolvedValue({
        ok: true,
        status: 200,
        statusText: 'OK',
        body: fakeStream(corruptContent),
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        fetch: mockFetch,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      await expect(client.ensureLayer('sess-1', manifest, ['sha256:img1'])).rejects.toThrow(
        /Downloaded layer mismatch/i,
      );
      const partialPath = join(tempDir, 'vm', 'stack-layers', `${sha256}.partial`);
      const finalPath = join(tempDir, 'vm', 'stack-layers', `${sha256}.squashfs`);
      expect(existsSync(partialPath)).toBe(false);
      expect(existsSync(finalPath)).toBe(false);
    });
  });

  describe('getVerifiedDiskPath', () => {
    it('returns path if verified, throws if missing or corrupted', async () => {
      const content = Buffer.from('ready-layer');
      const sha256 = createHash('sha256').update(content).digest('hex');
      const manifest = createSignedManifest({
        layer: { sha256, size: content.length },
        images: ['sha256:img1'],
      });

      const client = new StackLayerClient({
        gatewayOrigin: 'https://gateway.example.com',
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
      });

      await expect(client.getVerifiedDiskPath(manifest)).rejects.toThrow(/missing or corrupted/i);

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      writeFileSync(join(layersDir, `${sha256}.squashfs`), content);

      const path = await client.getVerifiedDiskPath(manifest);
      expect(path).toBe(join(layersDir, `${sha256}.squashfs`));
    });
  });

  describe('StackLayerClient with fake HTTP server (C3 multi-layer)', () => {
    let server: Server | undefined;
    let gatewayOrigin: string;

    function createSignedManifestV2(
      data: Partial<StackManifestV2> = {},
      keyId = 'prod-key-1',
      privateKey = prodKey.privateKey,
    ): SignedStackManifestV2 {
      const raw: Omit<SignedStackManifestV2, 'signature'> = {
        schemaVersion: 2,
        stackId: 'test-stack',
        arch: 'aarch64',
        family: 'maven',
        toolchainImage: 'maven:3.9.6-eclipse-temurin-21@sha256:' + 'b'.repeat(64),
        layer: {
          sha256: 'a'.repeat(64),
          size: 1024,
        },
        templates: [
          {
            kind: 'java',
            repository: 'https://github.com/example/repo.git',
            commit: 'c'.repeat(40),
          },
        ],
        keyId,
        ...data,
      };
      const jcs = canonicalizeJcs(raw);
      const signature = sign(null, Buffer.from(jcs, 'utf8'), privateKey).toString('base64');
      return {
        ...raw,
        signature,
      };
    }

    afterEach(async () => {
      const activeServer = server;
      if (activeServer !== undefined) {
        await new Promise<void>((resolve) => {
          activeServer.close(() => {
            resolve();
          });
        });
        server = undefined;
      }
    });

    it('v2 multi-layer: fetches manifests and downloads, verifies and caches blobs without cross-eviction', async () => {
      const mavenBlob = Buffer.from('maven-layer-data-payload-1234');
      const mavenSha = createHash('sha256').update(mavenBlob).digest('hex');
      const mavenManifest = createSignedManifestV2({
        family: 'maven',
        toolchainImage: 'maven:3.9.6-eclipse-temurin-21@sha256:' + '1'.repeat(64),
        layer: { sha256: mavenSha, size: mavenBlob.length },
      });

      const nodeBlob = Buffer.from('node-layer-data-payload-5678');
      const nodeSha = createHash('sha256').update(nodeBlob).digest('hex');
      const nodeManifest = createSignedManifestV2({
        family: 'node',
        toolchainImage: 'node:22-alpine@sha256:' + '2'.repeat(64),
        layer: { sha256: nodeSha, size: nodeBlob.length },
      });

      const s = createServer((req, res) => {
        const url = new URL(req.url ?? '/', `http://${req.headers.host}`);
        if (url.pathname.includes('/stack-layer/manifests')) {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(
            JSON.stringify({
              arch: 'aarch64',
              layers: [
                {
                  family: 'maven',
                  manifest: Buffer.from(JSON.stringify(mavenManifest)).toString('base64'),
                },
                {
                  family: 'node',
                  manifest: Buffer.from(JSON.stringify(nodeManifest)).toString('base64'),
                },
              ],
            }),
          );
          return;
        }

        if (url.pathname.includes(`/stack-layer/blob/${mavenSha}`)) {
          res.writeHead(200, {
            'Content-Type': 'application/octet-stream',
            'Content-Length': mavenBlob.length,
          });
          res.end(mavenBlob);
          return;
        }

        if (url.pathname.includes(`/stack-layer/blob/${nodeSha}`)) {
          res.writeHead(200, {
            'Content-Type': 'application/octet-stream',
            'Content-Length': nodeBlob.length,
          });
          res.end(nodeBlob);
          return;
        }

        res.writeHead(404);
        res.end();
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      const items = await client.fetchManifests('sess-v2', 'aarch64');
      expect(items).toHaveLength(2);
      const [item0, item1] = items;
      if (!item0 || !item1) throw new Error('expected 2 items');
      expect(item0.family).toBe('maven');
      expect(item0.isV1).toBe(false);
      expect(item1.family).toBe('node');
      expect(item1.isV1).toBe(false);

      const disks = await client.ensureLayers('sess-v2', items, [
        'sha256:' + '1'.repeat(64),
        'sha256:' + '2'.repeat(64),
      ]);
      expect(disks).toHaveLength(2);
      const [disk0, disk1] = disks;
      if (!disk0 || !disk1) throw new Error('expected 2 disks');
      expect(disk0.family).toBe('maven');
      expect(disk0.path).toBe(join(tempDir, 'vm', 'stack-layers', `${mavenSha}.squashfs`));
      expect(disk1.family).toBe('node');
      expect(disk1.path).toBe(join(tempDir, 'vm', 'stack-layers', `${nodeSha}.squashfs`));

      expect(existsSync(disk0.path)).toBe(true);
      expect(existsSync(disk1.path)).toBe(true);
      expect(readFileSync(disk0.path)).toEqual(mavenBlob);
      expect(readFileSync(disk1.path)).toEqual(nodeBlob);
    });

    it('v1 fallback: falls back to /manifest on 404 from /manifests', async () => {
      const v1Blob = Buffer.from('legacy-v1-single-maven-layer');
      const v1Sha = createHash('sha256').update(v1Blob).digest('hex');
      const v1Manifest = createSignedManifest({
        layer: { sha256: v1Sha, size: v1Blob.length },
        images: ['sha256:' + '1'.repeat(64)],
      });

      const s = createServer((req, res) => {
        const url = new URL(req.url ?? '/', `http://${req.headers.host}`);
        if (url.pathname.includes('/stack-layer/manifests')) {
          res.writeHead(404, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify({ error: 'Route not found' }));
          return;
        }

        if (url.pathname.includes('/stack-layer/manifest')) {
          res.writeHead(200, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify(v1Manifest));
          return;
        }

        if (url.pathname.includes(`/stack-layer/blob/${v1Sha}`)) {
          res.writeHead(200, {
            'Content-Type': 'application/octet-stream',
            'Content-Length': v1Blob.length,
          });
          res.end(v1Blob);
          return;
        }

        res.writeHead(404);
        res.end();
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      const items = await client.fetchManifests('sess-v1', 'aarch64');
      expect(items).toHaveLength(1);
      const [item0] = items;
      if (!item0) throw new Error('expected 1 item');
      expect(item0.family).toBe('maven');
      expect(item0.isV1).toBe(true);

      const disks = await client.ensureLayers('sess-v1', items, ['sha256:' + '1'.repeat(64)]);
      expect(disks).toHaveLength(1);
      const [disk0] = disks;
      if (!disk0) throw new Error('expected 1 disk');
      expect(disk0.family).toBe('maven');
      expect(disk0.isV1).toBe(true);
      expect(existsSync(disk0.path)).toBe(true);
      expect(readFileSync(disk0.path)).toEqual(v1Blob);
    });

    it('bad signature: rejects manifest with invalid Ed25519 signature', async () => {
      const manifest = createSignedManifestV2();
      const tampered = {
        ...manifest,
        signature: Buffer.from('invalid-signature-bytes').toString('base64'),
      };

      const s = createServer((_req, res) => {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            arch: 'aarch64',
            layers: [
              {
                family: 'maven',
                manifest: Buffer.from(JSON.stringify(tampered)).toString('base64'),
              },
            ],
          }),
        );
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      await expect(client.fetchManifests('sess-bad-sig', 'aarch64')).rejects.toMatchObject({
        code: 'signature_invalid',
      });
    });

    it('wrong arch: rejects manifest declaring mismatched architecture', async () => {
      const manifest = createSignedManifestV2({ arch: 'x86_64' });

      const s = createServer((_req, res) => {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            arch: 'x86_64',
            layers: [
              {
                family: 'maven',
                manifest: Buffer.from(JSON.stringify(manifest)).toString('base64'),
              },
            ],
          }),
        );
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      await expect(client.fetchManifests('sess-wrong-arch', 'aarch64')).rejects.toMatchObject({
        code: 'invalid_manifest',
      });
    });

    it('oversized: rejects manifest when layer size exceeds cap', async () => {
      const manifest = createSignedManifestV2({
        layer: { sha256: 'a'.repeat(64), size: DEFAULT_MAX_LAYER_BYTES + 1024 },
      });

      const s = createServer((_req, res) => {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            arch: 'aarch64',
            layers: [
              {
                family: 'maven',
                manifest: Buffer.from(JSON.stringify(manifest)).toString('base64'),
              },
            ],
          }),
        );
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      await expect(client.fetchManifests('sess-oversized', 'aarch64')).rejects.toMatchObject({
        code: 'size_exceeded',
      });
    });

    it('wrong family: rejects manifest declaring invalid family', async () => {
      const manifest = createSignedManifestV2({
        family: 'python' as unknown as 'maven',
      });

      const s = createServer((_req, res) => {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            arch: 'aarch64',
            layers: [
              {
                family: 'python',
                manifest: Buffer.from(JSON.stringify(manifest)).toString('base64'),
              },
            ],
          }),
        );
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      await expect(client.fetchManifests('sess-wrong-family', 'aarch64')).rejects.toMatchObject({
        code: 'invalid_manifest',
      });
    });

    it('tampered blob: rejects download when sha256 does not match manifest', async () => {
      const validBlob = Buffer.from('original-layer-content');
      const sha256 = createHash('sha256').update(validBlob).digest('hex');
      const manifest = createSignedManifestV2({
        layer: { sha256, size: validBlob.length },
      });
      const corruptedBlob = Buffer.from('corrupted-layer-bytes-diff');

      const s = createServer((req, res) => {
        const url = new URL(req.url ?? '/', `http://${req.headers.host}`);
        if (url.pathname.includes('/stack-layer/blob/')) {
          res.writeHead(200, {
            'Content-Type': 'application/octet-stream',
            'Content-Length': corruptedBlob.length,
          });
          res.end(corruptedBlob);
          return;
        }
        res.writeHead(404);
        res.end();
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      await expect(client.ensureLayer('sess-tampered', manifest, [])).rejects.toMatchObject({
        code: 'integrity_mismatch',
      });

      const finalPath = join(tempDir, 'vm', 'stack-layers', `${sha256}.squashfs`);
      const partialPath = join(tempDir, 'vm', 'stack-layers', `${sha256}.partial`);
      expect(existsSync(finalPath)).toBe(false);
      expect(existsSync(partialPath)).toBe(false);
    });

    it('resume: resumes partial download with Range header and verifies complete file', async () => {
      const part1 = Buffer.from('first-chunk-of-layer-');
      const part2 = Buffer.from('second-chunk-completing-layer');
      const fullBlob = Buffer.concat([part1, part2]);
      const sha256 = createHash('sha256').update(fullBlob).digest('hex');
      const manifest = createSignedManifestV2({
        layer: { sha256, size: fullBlob.length },
      });

      const layersDir = join(tempDir, 'vm', 'stack-layers');
      const { mkdirSync } = await import('node:fs');
      mkdirSync(layersDir, { recursive: true });
      const partialPath = join(layersDir, `${sha256}.partial`);
      // Pre-seed partial file
      writeFileSync(partialPath, part1);

      let rangeHeaderReceived: string | undefined;

      const s = createServer((req, res) => {
        rangeHeaderReceived = req.headers['range'];
        if (req.headers.range) {
          const match = /bytes=(\d+)-/.exec(req.headers.range);
          if (match && match[1]) {
            const start = parseInt(match[1], 10);
            const chunk = fullBlob.subarray(start);
            res.writeHead(206, {
              'Content-Range': `bytes ${start}-${fullBlob.length - 1}/${fullBlob.length}`,
              'Content-Length': chunk.length,
              'Content-Type': 'application/octet-stream',
            });
            res.end(chunk);
            return;
          }
        }

        res.writeHead(200, {
          'Content-Length': fullBlob.length,
          'Content-Type': 'application/octet-stream',
        });
        res.end(fullBlob);
      });
      server = s;

      await new Promise<void>((resolve) => {
        s.listen(0, '127.0.0.1', () => {
          resolve();
        });
      });
      const port = (s.address() as AddressInfo).port;
      gatewayOrigin = `http://127.0.0.1:${port}`;

      const client = new StackLayerClient({
        gatewayOrigin,
        appDataDir: tempDir,
        tokenProvider: () => Promise.resolve('test-token'),
        publicKeys: { 'prod-key-1': prodPublicKeyPem },
      });

      const diskPath = await client.ensureLayer('sess-resume', manifest, []);
      expect(diskPath).toBe(join(layersDir, `${sha256}.squashfs`));
      expect(readFileSync(diskPath)).toEqual(fullBlob);
      expect(rangeHeaderReceived).toBe(`bytes=${part1.length}-`);
    });
  });
});
