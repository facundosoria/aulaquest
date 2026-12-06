import { describe, expect, it, vi } from 'vitest';
import { err, ok } from '@tpi/contracts';
import { PortError } from '@tpi/core';
import type { IdeImageSource } from './docker-ide-provider';
import {
  createLocalBuildImageSource,
  createPlatformImageSources,
  createRegistryImageSource,
  toIdeImageSource,
} from './image-sources';
import { parseImageLock, type ImageLock } from '../image-lock';

const d = (char: string): `sha256:${string}` => `sha256:${char.repeat(64)}`;

function lock(overrides: Record<string, unknown> = {}): ImageLock {
  const parsed = parseImageLock({
    schema: 1,
    lockId: '2026-11-02.1',
    source: { commit: 'a'.repeat(40), run: 'run' },
    images: {
      ide: {
        repository: 'ghcr.io/org/tpi-ide',
        digest: d('1'),
        platforms: ['linux/amd64'],
        sizeBytes: 1000,
      },
      editorGateway: {
        repository: 'ghcr.io/org/tpi-editor-gateway',
        digest: d('2'),
        platforms: ['linux/amd64'],
      },
      egressProxy: {
        repository: 'ghcr.io/org/tpi-egress-proxy',
        digest: d('3'),
        platforms: ['linux/amd64'],
      },
    },
    ...overrides,
  });
  if (!parsed.ok) throw new Error(`the fixture lockfile must be valid: ${parsed.error.join('; ')}`);
  return parsed.value;
}

const devSource = (reference: string): IdeImageSource & { cancelled: number } => {
  const source = {
    cancelled: 0,
    resolve: vi.fn(() => Promise.resolve(reference)),
    cancel: () => {
      source.cancelled += 1;
    },
  };
  return source;
};

describe('the registry source (a packaged build)', () => {
  it('resolves to repository@digest from the lockfile, flagged as a registry image, with its size', async () => {
    const l = lock();
    const source = createRegistryImageSource(l, l.images.ide);
    expect(await source.resolve()).toEqual({
      reference: `ghcr.io/org/tpi-ide@${d('1')}`,
      digest: d('1'),
      origin: 'registry',
      sizeBytes: 1000,
    });
  });

  it('omits the size when the lockfile does not know it', async () => {
    const l = lock();
    expect(await createRegistryImageSource(l, l.images.editorGateway).resolve()).not.toHaveProperty(
      'sizeBytes',
    );
  });

  it('refuses a stub lockfile instead of pulling a placeholder', async () => {
    const l = lock({ lockId: 'stub-unpublished' });
    await expect(createRegistryImageSource(l, l.images.ide).resolve()).rejects.toMatchObject({
      code: 'not-found',
    });
  });

  it('has nothing to cancel: it never builds', () => {
    const l = lock();
    expect(createRegistryImageSource(l, l.images.ide)).not.toHaveProperty('cancel');
  });
});

describe('the local build source (a development build)', () => {
  it('splits the pinned reference of the built image: the digest is the image id, flagged as a local build', async () => {
    const source = createLocalBuildImageSource(devSource(`tpi-ide@${d('9')}`));
    expect(await source.resolve()).toEqual({
      reference: `tpi-ide@${d('9')}`,
      digest: d('9'),
      origin: 'local-build',
    });
  });

  it('passes the cancel of a build in flight through', () => {
    const dev = devSource(`tpi-ide@${d('9')}`);
    createLocalBuildImageSource(dev).cancel?.();
    expect(dev.cancelled).toBe(1);
  });

  it('refuses a reference that is not pinned by digest', async () => {
    await expect(
      createLocalBuildImageSource(devSource('tpi-ide:dev')).resolve(),
    ).rejects.toMatchObject({
      code: 'invalid-response',
    });
  });

  it('lets what the build raised through unchanged', async () => {
    const failing: IdeImageSource = {
      resolve: () => Promise.reject(new PortError('not-found', 'The IDE image is not built.')),
    };
    await expect(createLocalBuildImageSource(failing).resolve()).rejects.toMatchObject({
      code: 'not-found',
    });
  });
});

describe('which source a build uses', () => {
  const dev = () => ({
    ide: devSource(`tpi-ide@${d('a')}`),
    editorGateway: devSource(`tpi-editor-gateway@${d('b')}`),
    egressProxy: devSource(`tpi-egress-proxy@${d('c')}`),
  });

  it('an unpackaged build builds locally, whatever the lockfile says', async () => {
    const sources = createPlatformImageSources({ packaged: false, lock: ok(lock()), dev });
    expect((await sources.ide.resolve()).origin).toBe('local-build');
    expect((await sources.editorGateway.resolve()).origin).toBe('local-build');
    expect((await sources.egressProxy.resolve()).origin).toBe('local-build');
  });

  it('a packaged build pulls from the registry by the lockfile and never even creates a local source', async () => {
    const devFactory = vi.fn(dev);
    const sources = createPlatformImageSources({
      packaged: true,
      lock: ok(lock()),
      dev: devFactory,
    });
    expect(await sources.ide.resolve()).toMatchObject({
      reference: `ghcr.io/org/tpi-ide@${d('1')}`,
      origin: 'registry',
    });
    expect((await sources.editorGateway.resolve()).reference).toBe(
      `ghcr.io/org/tpi-editor-gateway@${d('2')}`,
    );
    expect((await sources.egressProxy.resolve()).reference).toBe(
      `ghcr.io/org/tpi-egress-proxy@${d('3')}`,
    );
    expect(devFactory).not.toHaveBeenCalled();
  });

  it('a packaged build with a stub lockfile has no images, and does not fall back to building', async () => {
    const devFactory = vi.fn(dev);
    const warnings: string[] = [];
    const sources = createPlatformImageSources({
      packaged: true,
      lock: ok(lock({ lockId: 'stub-unpublished' })),
      dev: devFactory,
      onWarning: (m) => warnings.push(m),
    });
    for (const source of [sources.ide, sources.editorGateway, sources.egressProxy]) {
      await expect(source.resolve()).rejects.toMatchObject({ code: 'not-found' });
    }
    expect(devFactory).not.toHaveBeenCalled();
    expect(warnings.join(' ')).toMatch(/stub/i);
  });

  it('a packaged build with an invalid lockfile has no images either, and says why', async () => {
    const devFactory = vi.fn(dev);
    const warnings: string[] = [];
    const sources = createPlatformImageSources({
      packaged: true,
      lock: err(['images.ide.digest must be sha256:<64 lowercase hex>']),
      dev: devFactory,
      onWarning: (m) => warnings.push(m),
    });
    await expect(sources.ide.resolve()).rejects.toMatchObject({ code: 'not-found' });
    expect(devFactory).not.toHaveBeenCalled();
    expect(warnings.join(' ')).toContain('images.ide.digest');
  });

  it('survives a logger that throws', async () => {
    const sources = createPlatformImageSources({
      packaged: true,
      lock: err(['broken']),
      dev,
      onWarning: () => {
        throw new Error('the log is gone');
      },
    });
    await expect(sources.ide.resolve()).rejects.toMatchObject({ code: 'not-found' });
  });
});

describe('toIdeImageSource (what the IDE provider and the gateways consume)', () => {
  it('hands the provider the plain reference and keeps the cancel', async () => {
    const dev = devSource(`tpi-ide@${d('9')}`);
    const adapted = toIdeImageSource(createLocalBuildImageSource(dev));
    expect(await adapted.resolve()).toBe(`tpi-ide@${d('9')}`);
    adapted.cancel?.();
    expect(dev.cancelled).toBe(1);
  });

  it('works for a source with nothing to cancel', async () => {
    const l = lock();
    const adapted = toIdeImageSource(createRegistryImageSource(l, l.images.ide));
    expect(await adapted.resolve()).toBe(`ghcr.io/org/tpi-ide@${d('1')}`);
    expect(() => {
      adapted.cancel?.();
    }).not.toThrow();
  });
});
