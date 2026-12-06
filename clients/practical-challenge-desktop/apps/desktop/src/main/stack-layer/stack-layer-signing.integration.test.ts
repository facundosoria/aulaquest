import { generateKeyPairSync } from 'node:crypto';
import { mkdtemp, mkdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { canonicalizeJcs } from '@tpi/contracts';
import { StackLayerClient, StackLayerError } from './stack-layer-client.js';

// Dynamically import build modules to integrate with real guest build signing implementation
// without requiring .d.ts files for .mjs build scripts.
interface BuildStackLayerResult {
  readonly layer: string;
  readonly manifest: {
    readonly schemaVersion: number;
    readonly stackId: string;
    readonly arch: string;
    readonly family: string;
    readonly toolchainImage: string;
    readonly templates: ReadonlyArray<{
      readonly kind: string;
      readonly repository: string;
      readonly commit: string;
    }>;
    readonly layer: {
      readonly sha256: string;
      readonly size: number;
    };
    readonly keyId: string;
    readonly signature: string;
  };
}

interface StackLayerBuildModule {
  readonly buildStackLayer: (
    options: {
      readonly family: string;
      readonly arch: string;
      readonly toolchainImage: string;
      readonly outDir: string;
      readonly templates: ReadonlyArray<{ readonly kind: string; readonly dir: string }>;
    },
    context?: {
      readonly runCommand?: (
        command: string,
        args: readonly string[],
      ) => Promise<{ stdout: string }>;
      readonly keyPem?: string;
      readonly templateMetadata?: Record<
        string,
        { readonly kind: string; readonly repository: string; readonly commit: string }
      >;
    },
  ) => Promise<BuildStackLayerResult>;
}

interface GuestImageModule {
  readonly canonicalJson: (value: unknown) => string;
}

describe('Stack layer build signing cross-component integration', () => {
  const roots: string[] = [];

  afterEach(async () => {
    await Promise.all(roots.splice(0).map((r) => rm(r, { recursive: true, force: true })));
  });

  it('produces a v2 manifest with the real build signing path and verifies it with StackLayerClient', async () => {
    const buildModulePath = '../../../../../images/guest/build/stack-layer.mjs';
    const guestImageModulePath = '../../../../../images/guest/build/guest-image.mjs';
    const buildModule = (await import(buildModulePath)) as unknown as StackLayerBuildModule;
    const guestImageModule = (await import(guestImageModulePath)) as unknown as GuestImageModule;

    const key = generateKeyPairSync('ed25519');
    const privateKeyPem = key.privateKey.export({ type: 'pkcs8', format: 'pem' });
    const publicKeyPem = key.publicKey.export({ type: 'spki', format: 'pem' });

    const root = await mkdtemp(join(tmpdir(), 'tpi-signing-test-'));
    roots.push(root);

    const templateDir = join(root, 'template');
    await mkdir(templateDir, { recursive: true });
    await writeFile(join(templateDir, 'package-lock.json'), '{}');

    const outDir = join(root, 'out');
    await mkdir(outDir, { recursive: true });

    const toolchainImage = `node:22@sha256:${'a'.repeat(64)}`;
    const templateCommit = 'b'.repeat(40);

    const runCommand = async (command: string, args: readonly string[]) => {
      if (command === 'docker') {
        const mountArg = args[args.indexOf('-v') + 1];
        if (!mountArg) throw new Error('Missing -v argument in docker call');
        const mount = mountArg.split(':')[0];
        if (!mount) throw new Error('Missing mount path');
        await mkdir(join(mount, 'node'), { recursive: true });
        await writeFile(join(mount, 'node', 'bin'), 'node');
        await mkdir(join(mount, 'npm-cache'), { recursive: true });
        await writeFile(join(mount, 'npm-cache', 'pkg'), 'cached');
        const indexDir = join(mount, 'npm-cache', '_cacache', 'index-v5');
        await mkdir(indexDir, { recursive: true });
        const entry = {
          key: 'make-fetch-happen:request-cache:https://example.test/pkg.tgz',
          integrity: 'sha512:abc',
          size: 6,
          time: 100,
          metadata: {
            url: 'https://example.test/pkg.tgz',
            resHeaders: { 'content-type': 'application/octet-stream' },
            options: { compress: true },
          },
        };
        await writeFile(join(indexDir, 'entry'), `\nunused\t${JSON.stringify(entry)}\n`);
      } else if (command === 'mksquashfs') {
        const targetPath = args[1];
        if (!targetPath) throw new Error('Missing target path for mksquashfs');
        await writeFile(targetPath, Buffer.from('mock-squashfs-content'));
      }
      return { stdout: '' };
    };

    const buildResult = await buildModule.buildStackLayer(
      {
        family: 'node',
        arch: 'x86_64',
        toolchainImage,
        outDir,
        templates: [{ kind: 'javascript', dir: templateDir }],
      },
      {
        runCommand,
        keyPem: privateKeyPem,
        templateMetadata: {
          javascript: {
            kind: 'javascript',
            repository: 'https://example.test/template.git',
            commit: templateCommit,
          },
        },
      },
    );

    const client = new StackLayerClient({
      gatewayOrigin: 'http://127.0.0.1:8080',
      appDataDir: join(root, 'app-data'),
      tokenProvider: () => Promise.resolve('test-token'),
      publicKeys: {
        'dev-only': publicKeyPem,
      },
    });

    // 1. Verify that canonicalJson matches canonicalizeJcs for the unsigned manifest
    const unsignedManifest = Object.fromEntries(
      Object.entries(buildResult.manifest).filter(([k]) => k !== 'signature'),
    );
    const cjString = guestImageModule.canonicalJson(unsignedManifest);
    const jcsString = canonicalizeJcs(unsignedManifest);
    expect(cjString).toBe(jcsString);

    // 2. Verify that StackLayerClient successfully verifies and parses the real signed manifest
    const verified = client.verifyAndParseManifest(buildResult.manifest, 'x86_64');

    expect(verified.schemaVersion).toBe(2);
    if (verified.schemaVersion !== 2) {
      throw new Error('Expected v2 manifest');
    }
    expect(verified.family).toBe('node');
    expect(verified.toolchainImage).toBe(toolchainImage);
    expect(verified.layer.sha256).toBe(buildResult.manifest.layer.sha256);
    expect(verified.templates).toHaveLength(1);
    expect(verified.templates?.[0]?.commit).toBe(templateCommit);

    // 3. Negative case: tampered field (modified commit hash)
    const tamperedManifest = {
      ...buildResult.manifest,
      templates: [
        {
          kind: 'javascript',
          repository: 'https://example.test/template.git',
          commit: 'c'.repeat(40),
        },
      ],
    };

    expect(() => client.verifyAndParseManifest(tamperedManifest, 'x86_64')).toThrow(
      StackLayerError,
    );

    try {
      client.verifyAndParseManifest(tamperedManifest, 'x86_64');
      expect.fail('Expected tampered manifest to fail verification');
    } catch (err) {
      expect(err).toBeInstanceOf(StackLayerError);
      expect((err as StackLayerError).code).toBe('signature_invalid');
    }

    // 4. Negative case: tampered signature string
    const tamperedSignatureManifest = {
      ...buildResult.manifest,
      signature: Buffer.from('invalid-signature-bytes').toString('base64'),
    };

    expect(() => client.verifyAndParseManifest(tamperedSignatureManifest, 'x86_64')).toThrow(
      StackLayerError,
    );
  });
});
