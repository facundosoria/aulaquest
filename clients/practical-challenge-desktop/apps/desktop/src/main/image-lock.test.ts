import { describe, expect, it } from 'vitest';
import bundled from '../../packaging/images.lock.json';
import { parseImageLock } from './image-lock';

const d = (char: string): string => `sha256:${char.repeat(64)}`;

const valid = () => ({
  schema: 1,
  lockId: '2026-11-02.1',
  source: { commit: 'a'.repeat(40), run: 'https://example.invalid/runs/1' },
  images: {
    ide: {
      repository: 'ghcr.io/org/tpi-ide',
      digest: d('1'),
      platforms: ['linux/amd64', 'linux/arm64'],
      sizeBytes: 1_190_000_000,
    },
    editorGateway: {
      repository: 'ghcr.io/org/tpi-editor-gateway',
      digest: d('2'),
      platforms: ['linux/amd64'],
      sizeBytes: 0,
    },
    egressProxy: {
      repository: 'ghcr.io/org/tpi-egress-proxy',
      digest: d('3'),
      platforms: ['linux/amd64'],
      sizeBytes: 50_000_000,
    },
  },
  mirrors: [],
  prefetch: [{ repository: 'maven', digest: d('4'), reason: 'baseline toolchain' }],
});

describe('parseImageLock (the images.lock.json format)', () => {
  it('reads a complete lockfile', () => {
    const result = parseImageLock(valid());
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value.lockId).toBe('2026-11-02.1');
    expect(result.value.stub).toBe(false);
    expect(result.value.images.ide).toEqual({
      repository: 'ghcr.io/org/tpi-ide',
      digest: d('1'),
      platforms: ['linux/amd64', 'linux/arm64'],
      sizeBytes: 1_190_000_000,
    });
    // 0 means "not measured": there is no size, and the disk check assumes one.
    expect(result.value.images.editorGateway.sizeBytes).toBeUndefined();
    expect(result.value.prefetch).toEqual([
      { repository: 'maven', digest: d('4'), reason: 'baseline toolchain' },
    ]);
    expect(result.value.mirrors).toEqual([]);
  });

  it('defaults the optional parts: no mirrors, nothing to prefetch', () => {
    const { schema, lockId, source, images } = valid();
    const result = parseImageLock({ schema, lockId, source, images });
    expect(result.ok && result.value.mirrors).toEqual([]);
    expect(result.ok && result.value.prefetch).toEqual([]);
  });

  it('marks a stub lockfile (nothing is published yet) so a packaged build refuses to pull it', () => {
    const result = parseImageLock({ ...valid(), lockId: 'stub-unpublished' });
    expect(result.ok && result.value.stub).toBe(true);
  });

  it('reads the labels an image records, and leaves them absent otherwise', () => {
    const lock = valid();
    const withLabels = parseImageLock({
      ...lock,
      images: {
        ...lock.images,
        ide: {
          ...lock.images.ide,
          labels: { 'tpi.ide.deadline-upload': '1', 'org.opencontainers.image.title': 'tpi-ide' },
        },
      },
    });
    expect(withLabels.ok && withLabels.value.images.ide.labels).toEqual({
      'tpi.ide.deadline-upload': '1',
      'org.opencontainers.image.title': 'tpi-ide',
    });
    const withoutLabels = parseImageLock(lock);
    expect(withoutLabels.ok && withoutLabels.value.images.ide.labels).toBeUndefined();
  });

  it.each<[string, (lock: ReturnType<typeof valid>) => unknown, string]>([
    ['a lockfile that is not an object', () => 'nope', 'lockfile'],
    ['another schema version', (l) => ({ ...l, schema: 2 }), 'schema'],
    ['a missing lock id', (l) => ({ ...l, lockId: '' }), 'lockId'],
    ['a missing source', (l) => ({ ...l, source: undefined }), 'source'],
    ['a source without a commit', (l) => ({ ...l, source: { run: 'x' } }), 'source.commit'],
    [
      'a missing platform image',
      (l) => ({ ...l, images: { ...l.images, ide: undefined } }),
      'images.ide',
    ],
    [
      'an image pinned by tag instead of digest',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, digest: 'latest' } } }),
      'images.ide.digest',
    ],
    [
      'a digest in upper case',
      (l) => ({
        ...l,
        images: { ...l.images, ide: { ...l.images.ide, digest: `sha256:${'A'.repeat(64)}` } },
      }),
      'images.ide.digest',
    ],
    [
      'a repository with a tag',
      (l) => ({
        ...l,
        images: { ...l.images, ide: { ...l.images.ide, repository: 'ghcr.io/org/tpi-ide:latest' } },
      }),
      'images.ide.repository',
    ],
    [
      'a repository with a digest',
      (l) => ({
        ...l,
        images: {
          ...l.images,
          ide: { ...l.images.ide, repository: `ghcr.io/org/tpi-ide@${d('1')}` },
        },
      }),
      'images.ide.repository',
    ],
    [
      'a repository without a registry',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, repository: 'tpi-ide' } } }),
      'images.ide.repository',
    ],
    [
      'a repository with a scheme or spaces',
      (l) => ({
        ...l,
        images: {
          ...l.images,
          ide: { ...l.images.ide, repository: 'https://ghcr.io/org/tpi-ide' },
        },
      }),
      'images.ide.repository',
    ],
    [
      'no platforms',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, platforms: [] } } }),
      'images.ide.platforms',
    ],
    [
      'a platform that is not os/arch',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, platforms: ['amd64'] } } }),
      'images.ide.platforms',
    ],
    [
      'a negative size',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, sizeBytes: -1 } } }),
      'images.ide.sizeBytes',
    ],
    [
      'a size that is not a whole number',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, sizeBytes: 1.5 } } }),
      'images.ide.sizeBytes',
    ],
    [
      'an unknown key (a typo that would silently be ignored)',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, digests: d('1') } } }),
      'images.ide.digests',
    ],
    [
      'labels that are not an object of names and values',
      (l) => ({ ...l, images: { ...l.images, ide: { ...l.images.ide, labels: ['1'] } } }),
      'images.ide.labels',
    ],
    [
      'a label name that is not a name',
      (l) => ({
        ...l,
        images: { ...l.images, ide: { ...l.images.ide, labels: { 'Bad Label': '1' } } },
      }),
      'images.ide.labels.Bad Label',
    ],
    [
      'a label value that is not text',
      (l) => ({
        ...l,
        images: {
          ...l.images,
          ide: { ...l.images.ide, labels: { 'tpi.ide.deadline-upload': 1 } },
        },
      }),
      'images.ide.labels.tpi.ide.deadline-upload',
    ],
    ['an unknown top-level key', (l) => ({ ...l, extra: true }), 'extra'],
    ['mirrors that are not text', (l) => ({ ...l, mirrors: [1] }), 'mirrors[0]'],
    [
      'a prefetch entry without a digest',
      (l) => ({ ...l, prefetch: [{ repository: 'maven', reason: 'x' }] }),
      'prefetch[0].digest',
    ],
    ['prefetch that is not a list', (l) => ({ ...l, prefetch: {} }), 'prefetch'],
  ])('refuses %s', (_what, mutate, path) => {
    const result = parseImageLock(mutate(valid()));
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error.join('\n')).toContain(path);
  });

  it('reports every problem at once', () => {
    const lock = valid();
    const result = parseImageLock({
      ...lock,
      schema: 9,
      images: { ...lock.images, ide: { ...lock.images.ide, digest: 'x' } },
    });
    expect(!result.ok && result.error.length).toBeGreaterThanOrEqual(2);
  });
});

describe('the lockfile compiled into the app (apps/desktop/packaging/images.lock.json)', () => {
  it('is valid and is a published (non-stub) lock', () => {
    const result = parseImageLock(bundled);
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value.stub).toBe(false);
  });
});

describe('the egress proxy image of the bundled lock', () => {
  // The service forwarder (`images/egress-proxy/forward.mjs`, added after this digest was published)
  // runs from the egress proxy image. This digest (tag `dev`, 2026-10-10) ships only proxy.mjs,
  // policy.mjs and write-config.mjs: every server run's forwarder exits 1 with MODULE_NOT_FOUND and
  // the servers never become ready ("No se pudieron iniciar los servidores").
  const STALE_WITHOUT_FORWARDER =
    'sha256:16dca024222f31ad205784a759f4d7edb7d8fdd316007b880150853420e8d46c';

  it('is not the image published before the forwarder script existed', () => {
    const result = parseImageLock(bundled);
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value.images.egressProxy.digest).not.toBe(STALE_WITHOUT_FORWARDER);
  });
});
