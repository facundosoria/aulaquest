import { describe, expect, it } from 'vitest';
import type { Digest } from '@tpi/contracts';
import {
  DEFAULT_DOTNET_IMAGE_BYTES,
  DEFAULT_MAVEN_IMAGE_BYTES,
  DEFAULT_NODE_IMAGE_BYTES,
  DEFAULT_UNKNOWN_IMAGE_BYTES,
} from '@tpi/core';
import { MAVEN_IMAGE } from '../example-stack';
import type { ImageLock } from '../image-lock';
import type { ToolchainCatalog } from './toolchain-catalog';
import { buildTutorialPlan, type TutorialPlan } from './tutorial-plan';

const dig = (char: string): Digest => `sha256:${char.repeat(64)}`;
// Deliberately not named like the Node toolchain: the family comes from the catalog, not the name.
const NODE_REF = `ghcr.io/org/sandbox-js@${dig('c')}`;
const CSHARP_REF = `mcr.microsoft.com/dotnet/sdk@${dig('d')}`;

const IDE_SIZE = 957_518_628;
const GATEWAY_SIZE = 241_509_598;
const PROXY_SIZE = 241_550_035;

const lock = (overrides: Partial<ImageLock> = {}): ImageLock => ({
  schema: 1,
  lockId: '2026-11-10.1',
  stub: false,
  source: { commit: 'a'.repeat(40), run: 'https://example.invalid/runs/1' },
  images: {
    ide: {
      repository: 'ghcr.io/org/tpi-ide',
      digest: dig('1'),
      platforms: ['linux/amd64'],
      sizeBytes: IDE_SIZE,
    },
    editorGateway: {
      repository: 'ghcr.io/org/tpi-editor-gateway',
      digest: dig('2'),
      platforms: ['linux/amd64'],
      sizeBytes: GATEWAY_SIZE,
    },
    egressProxy: {
      repository: 'ghcr.io/org/tpi-egress-proxy',
      digest: dig('3'),
      platforms: ['linux/amd64'],
      sizeBytes: PROXY_SIZE,
    },
  },
  mirrors: [],
  prefetch: [],
  ...overrides,
});

const catalogWith = (
  overrides: Partial<Record<'node' | 'csharp', ToolchainCatalog['node']>>,
): ToolchainCatalog => ({
  java: { family: 'java', status: 'ready', imageRef: MAVEN_IMAGE },
  node: overrides.node ?? { family: 'node', status: 'not-configured' },
  csharp: overrides.csharp ?? { family: 'csharp', status: 'not-configured' },
});

const readyNodeAndCsharp = (): ToolchainCatalog =>
  catalogWith({
    node: { family: 'node', status: 'ready', imageRef: NODE_REF },
    csharp: { family: 'csharp', status: 'ready', imageRef: CSHARP_REF },
  });

function expectPlan(result: ReturnType<typeof buildTutorialPlan>): TutorialPlan {
  if (!result.ok) throw new Error(`expected a plan, got ${result.reason}`);
  return result;
}

describe('buildTutorialPlan', () => {
  it('sizes each toolchain by its catalog family, whatever its image is called', () => {
    const plan = expectPlan(
      buildTutorialPlan({
        lock: lock(),
        catalog: readyNodeAndCsharp(),
        includeNodeAndCsharp: true,
      }),
    );
    const sizes = plan.images.slice(3).map((image) => image.sizeBytes);
    expect(sizes).toEqual([
      DEFAULT_MAVEN_IMAGE_BYTES,
      DEFAULT_NODE_IMAGE_BYTES,
      DEFAULT_DOTNET_IMAGE_BYTES,
    ]);
    expect(plan.totalBytes).toBe(
      IDE_SIZE +
        GATEWAY_SIZE +
        PROXY_SIZE +
        DEFAULT_MAVEN_IMAGE_BYTES +
        DEFAULT_NODE_IMAGE_BYTES +
        DEFAULT_DOTNET_IMAGE_BYTES,
    );
  });

  it('without the Node and C# box: the three platform images and Java only', () => {
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog: catalogWith({}), includeNodeAndCsharp: false }),
    );
    expect(plan.images.map((image) => image.role)).toEqual([
      'ide',
      'editor-gateway',
      'egress-proxy',
      'toolchain',
    ]);
    expect(plan.families).toEqual(['java']);
    expect(plan.omitted).toEqual([]);
    expect(plan.images[3]?.reference).toBe(MAVEN_IMAGE);
  });

  it('pins platform images as repository@digest with origin registry', () => {
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog: catalogWith({}), includeNodeAndCsharp: false }),
    );
    expect(plan.images[0]).toEqual({
      reference: `ghcr.io/org/tpi-ide@${dig('1')}`,
      role: 'ide',
      origin: 'registry',
      sizeBytes: IDE_SIZE,
    });
    for (const image of plan.images) expect(image.origin).toBe('registry');
  });

  it('with the box and both families ready: adds Node and C# after Java', () => {
    const plan = expectPlan(
      buildTutorialPlan({
        lock: lock(),
        catalog: readyNodeAndCsharp(),
        includeNodeAndCsharp: true,
      }),
    );
    expect(plan.images.map((image) => image.reference)).toEqual([
      `ghcr.io/org/tpi-ide@${dig('1')}`,
      `ghcr.io/org/tpi-editor-gateway@${dig('2')}`,
      `ghcr.io/org/tpi-egress-proxy@${dig('3')}`,
      MAVEN_IMAGE,
      NODE_REF,
      CSHARP_REF,
    ]);
    expect(plan.families).toEqual(['java', 'node', 'csharp']);
    expect(plan.omitted).toEqual([]);
  });

  it('omits a family the backend does not declare, and says so', () => {
    const plan = expectPlan(
      buildTutorialPlan({
        lock: lock(),
        catalog: catalogWith({
          node: { family: 'node', status: 'ready', imageRef: NODE_REF },
        }),
        includeNodeAndCsharp: true,
      }),
    );
    expect(plan.omitted).toEqual(['csharp']);
    expect(plan.families).toEqual(['java', 'node']);
    expect(plan.images.map((image) => image.reference)).not.toContain(CSHARP_REF);
  });

  it('never bakes a Node image when the backend omits Node', () => {
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog: catalogWith({}), includeNodeAndCsharp: true }),
    );
    expect(plan.omitted).toEqual(['node', 'csharp']);
    expect(plan.images).toHaveLength(4);
  });

  it('charges the lock size for platform images and the default for toolchains', () => {
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog: catalogWith({}), includeNodeAndCsharp: false }),
    );
    expect(plan.totalBytes).toBe(IDE_SIZE + GATEWAY_SIZE + PROXY_SIZE + DEFAULT_MAVEN_IMAGE_BYTES);
  });

  it('adds the Node default size to the total when Node is included', () => {
    const plan = expectPlan(
      buildTutorialPlan({
        lock: lock(),
        catalog: catalogWith({
          node: { family: 'node', status: 'ready', imageRef: NODE_REF },
        }),
        includeNodeAndCsharp: true,
      }),
    );
    expect(plan.totalBytes).toBe(
      IDE_SIZE + GATEWAY_SIZE + PROXY_SIZE + DEFAULT_MAVEN_IMAGE_BYTES + DEFAULT_NODE_IMAGE_BYTES,
    );
  });

  it('charges a conservative default for a platform image whose size the lock does not know', () => {
    const base = lock();
    const withoutIdeSize = lock({
      images: {
        ...base.images,
        ide: {
          repository: base.images.ide.repository,
          digest: base.images.ide.digest,
          platforms: ['linux/amd64'],
        },
      },
    });
    const plan = expectPlan(
      buildTutorialPlan({
        lock: withoutIdeSize,
        catalog: catalogWith({}),
        includeNodeAndCsharp: false,
      }),
    );
    expect(plan.images[0]).not.toHaveProperty('sizeBytes');
    expect(plan.totalBytes).toBe(
      DEFAULT_UNKNOWN_IMAGE_BYTES + GATEWAY_SIZE + PROXY_SIZE + DEFAULT_MAVEN_IMAGE_BYTES,
    );
  });

  it('reports a stub lock as unusable', () => {
    expect(
      buildTutorialPlan({
        lock: lock({ stub: true, lockId: 'stub-2026-11-02' }),
        catalog: catalogWith({}),
        includeNodeAndCsharp: false,
      }),
    ).toEqual({ ok: false, reason: 'lock-unusable' });
  });

  it('reports a lock that failed to parse as unusable', () => {
    expect(
      buildTutorialPlan({
        lock: { ok: false, error: ['schema must be 1'] },
        catalog: catalogWith({}),
        includeNodeAndCsharp: false,
      }),
    ).toEqual({ ok: false, reason: 'lock-unusable' });
  });

  it('accepts a parsed lock Result and uses its value', () => {
    const plan = buildTutorialPlan({
      lock: { ok: true, value: lock() },
      catalog: catalogWith({}),
      includeNodeAndCsharp: false,
    });
    expect(plan.ok).toBe(true);
  });

  it('reports a lock with an empty repository as unusable', () => {
    const base = lock();
    expect(
      buildTutorialPlan({
        lock: lock({
          images: { ...base.images, egressProxy: { ...base.images.egressProxy, repository: ' ' } },
        }),
        catalog: catalogWith({}),
        includeNodeAndCsharp: false,
      }),
    ).toEqual({ ok: false, reason: 'lock-unusable' });
  });

  it('plans the platform and the available toolchains, and no Java, when Java is not declared', () => {
    const catalog: ToolchainCatalog = {
      ...readyNodeAndCsharp(),
      java: { family: 'java', status: 'not-configured' },
    };
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog, includeNodeAndCsharp: true }),
    );
    expect(plan.javaAvailable).toBe(false);
    expect(plan.families).toEqual(['node', 'csharp']);
    expect(plan.images.map((image) => image.role)).toEqual([
      'ide',
      'editor-gateway',
      'egress-proxy',
      'toolchain',
      'toolchain',
    ]);
    // Nothing replaces Java: no image of the plan is a Java one.
    expect(plan.images.map((image) => image.reference)).not.toContain(MAVEN_IMAGE);
  });

  it('plans only the platform when nothing else is available', () => {
    const catalog: ToolchainCatalog = {
      ...catalogWith({}),
      java: { family: 'java', status: 'not-configured' },
    };
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog, includeNodeAndCsharp: false }),
    );
    expect(plan.families).toEqual([]);
    expect(plan.images).toHaveLength(3);
  });

  it('marks Java as available when the catalog declares it', () => {
    const plan = expectPlan(
      buildTutorialPlan({ lock: lock(), catalog: catalogWith({}), includeNodeAndCsharp: false }),
    );
    expect(plan.javaAvailable).toBe(true);
  });
});
