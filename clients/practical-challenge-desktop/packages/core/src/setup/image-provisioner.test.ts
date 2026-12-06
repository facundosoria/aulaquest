import { describe, expect, it } from 'vitest';
import type { Digest } from '@tpi/contracts';
import { createCancellationToken } from '../cancellation';
import { PortError } from '../errors';
import { GIB } from '../requirements';
import { DEFAULT_MAVEN_IMAGE_BYTES } from '../image-sizes';
import { createFakeDiskHost, createFakeImageEngine } from '../testing/image-fakes';
import {
  IMAGE_DISK_HEADROOM_BYTES,
  createImageProvisioner,
  type ImageProgress,
  type ImageToEnsure,
} from './image-provisioner';

const digest = (char: string): Digest => `sha256:${char.repeat(64)}`;
const MAVEN = `maven@${digest('a')}`;
const POSTGRES = `postgres@${digest('b')}`;
const IDE = `ghcr.io/org/tpi-ide@${digest('c')}`;
const GATEWAY = `ghcr.io/org/tpi-editor-gateway@${digest('d')}`;

const toolchain = (reference: string): ImageToEnsure => ({
  reference,
  role: 'toolchain',
  origin: 'registry',
});
const registry = (reference: string, role: ImageToEnsure['role']): ImageToEnsure => ({
  reference,
  role,
  origin: 'registry',
});

function setup() {
  const engine = createFakeImageEngine();
  const host = createFakeDiskHost();
  const warnings: string[] = [];
  const provisioner = createImageProvisioner({
    engine,
    host,
    onWarning: (message) => warnings.push(message),
  });
  const progress: ImageProgress[] = [];
  const signal = createCancellationToken();
  const options = {
    signal,
    onProgress: (p: ImageProgress) => progress.push(p),
  };
  return { engine, host, warnings, provisioner, progress, signal, options };
}

describe('ensuring images by digest', () => {
  it('skips what is already there and reports the digest the engine holds', async () => {
    const t = setup();
    t.engine.have(MAVEN);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toEqual({
      kind: 'ensured',
      images: [
        {
          reference: MAVEN,
          digest: digest('a'),
          role: 'toolchain',
          origin: 'registry',
          pulled: false,
        },
      ],
    });
    expect(t.engine.pulls).toEqual([]);
    expect(t.progress.at(-1)).toEqual({ done: 1, total: 1 });
  });

  it('pulls every missing image in order, one by one, with progress', async () => {
    const t = setup();
    const outcome = await t.provisioner.ensure(
      [registry(IDE, 'ide'), registry(GATEWAY, 'editor-gateway'), toolchain(MAVEN)],
      t.options,
    );
    expect(t.engine.pulls).toEqual([IDE, GATEWAY, MAVEN]);
    expect(outcome.kind).toBe('ensured');
    if (outcome.kind === 'ensured') {
      expect(outcome.images.map((i) => [i.role, i.pulled, i.digest])).toEqual([
        ['ide', true, digest('c')],
        ['editor-gateway', true, digest('d')],
        ['toolchain', true, digest('a')],
      ]);
    }
    expect(t.progress).toEqual([
      { done: 0, total: 3 },
      { done: 0, total: 3, current: 'ide' },
      { done: 1, total: 3 },
      { done: 1, total: 3, current: 'editor-gateway' },
      { done: 2, total: 3 },
      { done: 2, total: 3, current: 'toolchain' },
      { done: 3, total: 3 },
    ]);
  });

  it('pulls only what is missing and counts the rest as done from the start', async () => {
    const t = setup();
    t.engine.have(IDE);
    const outcome = await t.provisioner.ensure([registry(IDE, 'ide'), toolchain(MAVEN)], t.options);
    expect(t.engine.pulls).toEqual([MAVEN]);
    expect(t.progress[0]).toEqual({ done: 1, total: 2 });
    expect(outcome.kind).toBe('ensured');
  });

  it('downloads an image declared twice once, and still answers for every entry', async () => {
    const t = setup();
    const outcome = await t.provisioner.ensure(
      [toolchain(MAVEN), { reference: MAVEN, role: 'service', origin: 'registry' }],
      t.options,
    );
    expect(t.engine.pulls).toEqual([MAVEN]);
    expect(outcome.kind === 'ensured' && outcome.images.map((i) => i.role)).toEqual([
      'toolchain',
      'service',
    ]);
    expect(t.progress.at(-1)).toEqual({ done: 1, total: 1 });
  });

  it('refuses a reference that is not pinned by digest without touching the engine', async () => {
    const t = setup();
    const outcome = await t.provisioner.ensure([toolchain('maven:3.9')], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'digest-mismatch' } });
    expect(t.engine.calls).toEqual([]);
  });
});

describe('a digest that does not match', () => {
  it('is a digest-mismatch, names the image, and keeps what was already pulled', async () => {
    const t = setup();
    t.engine.script(POSTGRES, new PortError('integrity', 'the pulled image does not match'));
    const outcome = await t.provisioner.ensure(
      [toolchain(MAVEN), { reference: POSTGRES, role: 'service', origin: 'registry' }],
      t.options,
    );
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: { reason: 'digest-mismatch', role: 'service' },
    });
    // Nothing is deleted: the toolchain that was pulled before the failure is still there and listed.
    expect(t.engine.images.has(MAVEN)).toBe(true);
    expect(outcome.kind === 'failed' && outcome.ensured.map((i) => i.reference)).toEqual([MAVEN]);
  });

  it('is not retried by the provisioner itself: one pull attempt, then it stops', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('integrity', 'mismatch'));
    await t.provisioner.ensure([toolchain(MAVEN), toolchain(POSTGRES)], t.options);
    expect(t.engine.pulls).toEqual([MAVEN]);
  });

  it('is also what an engine that holds another digest than the one asked for amounts to', async () => {
    const t = setup();
    t.engine.have(MAVEN);
    t.engine.lie(MAVEN, { id: digest('1'), repoDigests: [`maven@${digest('f')}`] });
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: { reason: 'digest-mismatch', role: 'toolchain' },
    });
  });
});

describe('an unreachable registry', () => {
  it('fails as network and then converges on a later call without downloading twice', async () => {
    const t = setup();
    t.engine.script(POSTGRES, new PortError('network', 'dial tcp: no such host'), 'ok');
    const images = [toolchain(MAVEN), toolchain(POSTGRES)];

    const first = await t.provisioner.ensure(images, t.options);
    expect(first).toMatchObject({ kind: 'failed', failure: { reason: 'network' } });
    expect(first.kind === 'failed' && first.ensured.map((i) => i.reference)).toEqual([MAVEN]);

    // The network is back: the image that was pulled is not pulled again.
    const second = await t.provisioner.ensure(images, t.options);
    expect(second.kind).toBe('ensured');
    expect(t.engine.pulls).toEqual([MAVEN, POSTGRES, POSTGRES]);
  });

  it('reports a slow pull separately from a connection failure', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('timeout', 'Docker timed out while trying to pull'));
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'pull-timeout' } });
  });

  it('carries the Retry-After of a throttling registry', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('rate-limited', 'toomanyrequests', { retryAfterSec: 30 }));
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: { reason: 'registry-unavailable', retryAfterSec: 30, role: 'toolchain' },
    });
  });

  it('does not invent a Retry-After when the registry gave none', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('rate-limited', 'HTTP status: 503'));
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind === 'failed' && outcome.failure).toEqual({
      reason: 'registry-unavailable',
      role: 'toolchain',
    });
  });
});

describe('other pull failures', () => {
  it.each<[string, PortError, string]>([
    [
      'a manifest that does not exist',
      new PortError('not-found', 'manifest unknown'),
      'image-not-found',
    ],
    [
      'a repository the registry will not serve',
      new PortError('denied', 'pull access denied'),
      'image-not-found',
    ],
    ['a full disk', new PortError('disk-full', 'no space left on device'), 'disk-full'],
    ['a daemon that stopped', new PortError('unavailable', 'Cannot connect'), 'daemon-unavailable'],
    [
      'a daemon that refuses this user (DSK-031)',
      new PortError('permission', 'permission denied on docker.sock'),
      'docker-permission',
    ],
    ['something unforeseen', new PortError('unknown', 'who knows'), 'internal'],
    ['a conflict', new PortError('conflict', 'in use'), 'internal'],
  ])('maps %s to %s', async (_what, error, reason) => {
    const t = setup();
    t.engine.script(MAVEN, error);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason, role: 'toolchain' } });
  });

  it('maps an error that is not a PortError to internal and logs only its name', async () => {
    const t = setup();
    t.engine.script(MAVEN, new TypeError('secret path /home/x') as unknown as PortError);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'internal' } });
    expect(t.warnings.join(' ')).toContain('TypeError');
    expect(t.warnings.join(' ')).not.toContain('/home/x');
  });

  it('reports a daemon that fails while the images are being checked', async () => {
    const t = setup();
    t.engine.breakWith(new PortError('unavailable', 'Cannot connect to the Docker daemon'));
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'daemon-unavailable' } });
  });
});

describe('cancelling', () => {
  it('kills the pull in flight, stops before the next image and removes nothing', async () => {
    const t = setup();
    t.engine.have(IDE);
    t.engine.script(MAVEN, 'hold');
    const running = t.provisioner.ensure(
      [registry(IDE, 'ide'), toolchain(MAVEN), toolchain(POSTGRES)],
      t.options,
    );
    await t.engine.pullStarted(MAVEN);
    t.signal.abort();
    const outcome = await running;
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
    expect(t.engine.pulls).toEqual([MAVEN]);
    expect(t.engine.images.has(IDE)).toBe(true);
    expect(outcome.kind === 'failed' && outcome.ensured.map((i) => i.reference)).toEqual([IDE]);
  });

  it('does not even look at the engine when it is cancelled already', async () => {
    const t = setup();
    t.signal.abort();
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
    expect(t.engine.calls).toEqual([]);
  });

  it('stops after the disk check when cancelled meanwhile', async () => {
    const t = setup();
    const gate = createFakeDiskHost();
    const provisioner = createImageProvisioner({
      engine: t.engine,
      host: {
        freeDiskBytes: () => {
          t.signal.abort();
          return gate.freeDiskBytes();
        },
      },
    });
    const outcome = await provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
    expect(t.engine.pulls).toEqual([]);
  });
});

describe('the disk pre-check', () => {
  it('refuses to start downloading when the known sizes plus the headroom do not fit', async () => {
    const t = setup();
    t.host.free.set(undefined, 5 * GIB);
    const outcome = await t.provisioner.ensure(
      [{ ...registry(IDE, 'ide'), sizeBytes: 4 * GIB }],
      t.options,
    );
    expect(outcome).toEqual({
      kind: 'failed',
      failure: {
        reason: 'disk-full',
        disk: { requiredBytes: 4 * GIB + IMAGE_DISK_HEADROOM_BYTES, freeBytes: 5 * GIB },
      },
      ensured: [],
    });
    expect(t.engine.pulls).toEqual([]);
  });

  it.each([undefined, 0])(
    'reserves a conservative default instead of skipping the check when the size is unknown (%s)',
    async (sizeBytes) => {
      const t = setup();
      t.host.free.set(undefined, 1);
      const outcome = await t.provisioner.ensure(
        [{ ...toolchain(MAVEN), ...(sizeBytes === undefined ? {} : { sizeBytes }) }],
        t.options,
      );
      expect(outcome).toMatchObject({
        kind: 'failed',
        failure: {
          reason: 'disk-full',
          disk: {
            requiredBytes: DEFAULT_MAVEN_IMAGE_BYTES + IMAGE_DISK_HEADROOM_BYTES,
            freeBytes: 1,
          },
        },
      });
      expect(t.warnings.join(' ')).toMatch(/conservative defaults/i);
      expect(t.engine.pulls).toEqual([]);
    },
  );

  it('uses a measured engine size when the lock does not supply one', async () => {
    const t = setup();
    t.engine.lie(MAVEN, { id: digest('9'), repoDigests: [MAVEN], sizeBytes: 4 * GIB });
    t.host.free.set(undefined, 5 * GIB);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'disk-full' } });
    expect(t.engine.pulls).toEqual([]);
  });

  it('adds the default for the part of the missing set without a size', async () => {
    const t = setup();
    t.host.free.set(undefined, GIB);
    const outcome = await t.provisioner.ensure(
      [{ ...registry(IDE, 'ide'), sizeBytes: 4 * GIB }, toolchain(MAVEN)],
      t.options,
    );
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: {
        reason: 'disk-full',
        disk: {
          requiredBytes: 4 * GIB + DEFAULT_MAVEN_IMAGE_BYTES + IMAGE_DISK_HEADROOM_BYTES,
          freeBytes: GIB,
        },
      },
    });
    expect(t.warnings.join(' ')).toMatch(/conservative defaults/i);
  });

  it('counts only what is missing', async () => {
    const t = setup();
    t.engine.have(IDE);
    t.host.free.set(undefined, IMAGE_DISK_HEADROOM_BYTES + 2 * GIB);
    const outcome = await t.provisioner.ensure(
      [
        { ...registry(IDE, 'ide'), sizeBytes: 50 * GIB },
        { ...toolchain(MAVEN), sizeBytes: 2 * GIB },
      ],
      t.options,
    );
    expect(outcome.kind).toBe('ensured');
  });

  it('is skipped entirely when nothing has to be downloaded', async () => {
    const t = setup();
    t.engine.have(MAVEN);
    t.host.free.set(undefined, 0);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind).toBe('ensured');
  });

  it('uses the scarcest of the workspace disk and the Docker data root', async () => {
    const t = setup();
    t.engine.dataRootPath = '/var/lib/docker';
    t.host.free.set('/var/lib/docker', 1 * GIB);
    const outcome = await t.provisioner.ensure(
      [{ ...toolchain(MAVEN), sizeBytes: GIB }],
      t.options,
    );
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'disk-full' } });
  });

  it('attaches the measured amounts when the pull itself runs out of disk', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('disk-full', 'no space left on device'));
    t.host.free.set(undefined, 3 * GIB);
    const outcome = await t.provisioner.ensure(
      [{ ...toolchain(MAVEN), sizeBytes: GIB }],
      t.options,
    );
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: {
        reason: 'disk-full',
        role: 'toolchain',
        disk: { requiredBytes: GIB + IMAGE_DISK_HEADROOM_BYTES, freeBytes: 3 * GIB },
      },
    });
    // No automatic retry: the student frees space and retries by hand.
    expect(t.engine.pulls).toEqual([MAVEN]);
  });

  it('does not block on a disk it cannot read: the pull reports a full disk itself', async () => {
    const t = setup();
    t.host.failing = true;
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind).toBe('ensured');
  });

  it('does not block on a data root it cannot measure', async () => {
    const t = setup();
    t.engine.dataRootPath = '/var/lib/docker';
    const brokenRoot = createImageProvisioner({
      engine: { ...t.engine, dataRoot: () => Promise.reject(new Error('no root')) },
      host: t.host,
    });
    const outcome = await brokenRoot.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind).toBe('ensured');
  });
});

describe('local builds (a development image)', () => {
  const LOCAL = `tpi-ide@${digest('e')}`;
  const local: ImageToEnsure = { reference: LOCAL, role: 'ide', origin: 'local-build' };

  it('are verified, never pulled, and reported with the id of the image', async () => {
    const t = setup();
    t.engine.have(LOCAL, { id: digest('e'), repoDigests: [] });
    const outcome = await t.provisioner.ensure([local], t.options);
    expect(t.engine.pulls).toEqual([]);
    expect(outcome).toEqual({
      kind: 'ensured',
      images: [
        {
          reference: LOCAL,
          digest: digest('e'),
          role: 'ide',
          origin: 'local-build',
          pulled: false,
        },
      ],
    });
  });

  it('that are missing cannot be pulled: the installation or the build is what is broken', async () => {
    const t = setup();
    const outcome = await t.provisioner.ensure([local], t.options);
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: { reason: 'image-not-found', role: 'ide' },
    });
    expect(t.engine.pulls).toEqual([]);
  });

  it('whose id is not the one of the reference are a mismatch', async () => {
    const t = setup();
    t.engine.have(LOCAL, { id: digest('e'), repoDigests: [] });
    t.engine.lie(LOCAL, { id: digest('1'), repoDigests: [] });
    const outcome = await t.provisioner.ensure([local], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'digest-mismatch' } });
  });
});

describe('reading the images back', () => {
  it('falls back to the verified digest when the engine cannot describe the image', async () => {
    const t = setup();
    t.engine.have(MAVEN);
    t.engine.lie(MAVEN, undefined);
    const outcome = await t.provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind === 'ensured' && outcome.images[0]?.digest).toBe(digest('a'));
  });

  it('falls back with a warning when describing the image fails', async () => {
    const t = setup();
    t.engine.have(MAVEN);
    const provisioner = createImageProvisioner({
      engine: { ...t.engine, inspectImage: () => Promise.reject(new Error('flaky')) },
      host: t.host,
      onWarning: (message) => t.warnings.push(message),
    });
    const outcome = await provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome.kind).toBe('ensured');
    expect(t.warnings.join(' ')).toMatch(/could not describe the toolchain image/);
  });

  it('survives a logger that throws', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('network', 'x'));
    const provisioner = createImageProvisioner({
      engine: t.engine,
      host: t.host,
      onWarning: () => {
        throw new Error('the log is gone');
      },
    });
    const outcome = await provisioner.ensure([toolchain(MAVEN)], t.options);
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'network' } });
  });
});
