import { describe, expect, it } from 'vitest';
import { parseStack, type Digest, type PinnedImage, type Stack } from '@tpi/contracts';
import { createCancellationToken } from '../cancellation';
import { PortError } from '../errors';
import type { ImageSourcePort, ResolvedImage } from '../ports/image-source';
import { createFakeDiskHost, createFakeImageEngine } from '../testing/image-fakes';
import { GIB } from '../requirements';
import { storedSession, exchangeResponse } from '../testing/fakes';
import { createImageProvisioner, type ImageProvisionerPort } from './image-provisioner';
import { createImagesStep } from './images-step';
import type { SetupContext, SetupDetail, StepOutcome } from './types';

const digest = (char: string): Digest => `sha256:${char.repeat(64)}`;
const MAVEN = `maven@${digest('a')}`;
const POSTGRES = `postgres@${digest('b')}`;
const EXAMPLE_MAVEN = `maven@${digest('e')}`;
const IDE = `ghcr.io/org/tpi-ide@${digest('1')}`;
const GATEWAY = `ghcr.io/org/tpi-editor-gateway@${digest('2')}`;
const PROXY = `ghcr.io/org/tpi-egress-proxy@${digest('3')}`;

function stackOf(toolchain: string, service?: string): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: toolchain,
        workdir: '/workspace',
        kinds: ['BUILD'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 64 },
      },
    ],
    services:
      service === undefined
        ? []
        : [{ alias: 'db', image: service, limits: { cpus: 1, memoryMb: 256 } }],
  });
  if (!parsed.ok) throw new Error('the fixture stack must be valid');
  return parsed.value;
}

const source = (reference: string, extra: Partial<ResolvedImage> = {}): ImageSourcePort => ({
  resolve: () =>
    Promise.resolve({
      reference,
      digest: reference.slice(reference.indexOf('@') + 1) as Digest,
      origin: 'registry',
      ...extra,
    }),
});

function context(stack: Stack): SetupContext {
  const stored = storedSession();
  return {
    sessionId: stored.sessionId,
    attempt: { key: 's-1', source: 'session-fallback', workspaceVolume: 'tpi-ws-s-1' },
    repo: { url: stored.repo.url, branch: stored.repo.branch },
    stack,
    deliveredStack: stack,
    stackWire: exchangeResponse().stackWire,
    stackHash: 'f'.repeat(64),
  };
}

function setup(
  options: {
    substitute?: boolean;
    helpers?: readonly PinnedImage[];
    sources?: Partial<Record<'ide' | 'editorGateway' | 'egressProxy', ImageSourcePort>>;
  } = {},
) {
  const engine = createFakeImageEngine();
  const host = createFakeDiskHost();
  const warnings: string[] = [];
  const provisioner = createImageProvisioner({ engine, host });
  const sources = {
    ide: source(IDE, { sizeBytes: 1 * GIB }),
    editorGateway: source(GATEWAY),
    egressProxy: source(PROXY),
    ...options.sources,
  };
  const step = createImagesStep({
    provisioner,
    sources,
    ...(options.substitute === true ? { substituteStack: () => stackOf(EXAMPLE_MAVEN) } : {}),
    ...(options.helpers === undefined ? {} : { extraImages: () => options.helpers ?? [] }),
    onWarning: (message) => warnings.push(message),
  });
  const details: SetupDetail[] = [];
  const signal = createCancellationToken();
  const run = (ctx = context(stackOf(MAVEN, POSTGRES))): Promise<StepOutcome> =>
    step.run(ctx, { signal, onDetail: (detail) => details.push(detail) });
  return { engine, host, warnings, details, signal, run, sources };
}

describe('the images step (DSK-005, DSK-016)', () => {
  it('ensures the platform images and every image of the stack, and hands the verified ones on', async () => {
    const t = setup();
    const outcome = await t.run();
    expect(t.engine.pulls).toEqual([IDE, GATEWAY, PROXY, MAVEN, POSTGRES]);
    expect(outcome.kind).toBe('done');
    if (outcome.kind !== 'done') return;
    expect(outcome.images?.map((i) => [i.role, i.digest, i.pulled])).toEqual([
      ['ide', digest('1'), true],
      ['editor-gateway', digest('2'), true],
      ['egress-proxy', digest('3'), true],
      ['toolchain', digest('a'), true],
      ['service', digest('b'), true],
    ]);
    // Nothing was substituted: the stack that runs is the delivered one.
    expect(outcome.stack).toBeUndefined();
    expect(outcome.notice).toBeUndefined();
  });

  it('pulls the SQL runner image of the stack and reports it as sql-runner', async () => {
    const sql = `registro.example.invalid/aulaquest/sandbox-sql-h2@${digest('9')}`;
    const stack = parseStack({
      schemaVersion: 1,
      toolchains: [],
      runnerImages: [{ name: 'sql', image: sql }],
    });
    if (!stack.ok) throw new Error('the fixture stack must be valid');
    const t = setup();

    const outcome = await t.run(context(stack.value));

    expect(t.engine.pulls).toContain(sql);
    expect(outcome.kind === 'done' && outcome.images?.map((i) => i.role)).toContain('sql-runner');
  });

  it('ensures the images the repository provisioner runs, and fails as a broken environment when one is missing (P3)', async () => {
    const helper = { repository: 'ghcr.io/org/git-helper', digest: digest('c') };
    const t = setup({ helpers: [helper] });
    const outcome = await t.run();
    expect(t.engine.pulls).toEqual([
      IDE,
      GATEWAY,
      PROXY,
      `ghcr.io/org/git-helper@${digest('c')}`,
      MAVEN,
      POSTGRES,
    ]);
    expect(outcome.kind === 'done' && outcome.images?.map((i) => i.role)).toContain(
      'repository-provisioner',
    );

    const missing = setup({ helpers: [helper] });
    missing.engine.script(
      `ghcr.io/org/git-helper@${digest('c')}`,
      new PortError('not-found', 'gone'),
    );
    expect(await missing.run()).toMatchObject({
      kind: 'failed',
      failure: { reason: 'environment-missing', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
    });
  });

  it('shows "image n of m" while it works', async () => {
    const t = setup();
    await t.run();
    // First "checking" (total 0: the sources are being resolved), then image n of m.
    expect(t.details[0]).toEqual({ kind: 'images', done: 0, total: 0 });
    expect(t.details[1]).toEqual({ kind: 'images', done: 0, total: 5 });
    expect(t.details.at(-1)).toEqual({ kind: 'images', done: 5, total: 5 });
    expect(t.details.every((d) => d.kind === 'images')).toBe(true);
  });

  it('names the image being downloaded, so the screen can say what it is and why (C5)', async () => {
    const t = setup();
    await t.run();
    const downloading = t.details.filter((d) => d.kind === 'images' && d.current !== undefined);
    expect(downloading).toEqual([
      { kind: 'images', done: 0, total: 5, current: 'ide' },
      { kind: 'images', done: 1, total: 5, current: 'editor-gateway' },
      { kind: 'images', done: 2, total: 5, current: 'egress-proxy' },
      { kind: 'images', done: 3, total: 5, current: 'toolchain' },
      { kind: 'images', done: 4, total: 5, current: 'service' },
    ]);
  });

  it('skips what is already there, so a repeated run downloads nothing', async () => {
    const t = setup();
    await t.run();
    t.engine.pulls.length = 0;
    const again = await t.run();
    expect(t.engine.pulls).toEqual([]);
    expect(again.kind === 'done' && again.images?.every((i) => !i.pulled)).toBe(true);
  });

  it('gives the provisioner the size the lockfile declares for a platform image', async () => {
    const seen: number[] = [];
    const provisioner: ImageProvisionerPort = {
      ensure: (images) => {
        seen.push(...images.flatMap((i) => (i.sizeBytes === undefined ? [] : [i.sizeBytes])));
        return Promise.resolve({ kind: 'ensured', images: [] });
      },
    };
    const step = createImagesStep({
      provisioner,
      sources: {
        ide: source(IDE, { sizeBytes: 123 }),
        editorGateway: source(GATEWAY),
        egressProxy: source(PROXY),
      },
    });
    await step.run(context(stackOf(MAVEN)), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(seen).toEqual([123]);
  });

  it('reports a local build with its own origin', async () => {
    const t = setup({
      sources: { ide: source(`tpi-ide@${digest('9')}`, { origin: 'local-build' }) },
    });
    t.engine.have(`tpi-ide@${digest('9')}`, { id: digest('9'), repoDigests: [] });
    const outcome = await t.run();
    expect(outcome.kind === 'done' && outcome.images?.[0]).toMatchObject({
      role: 'ide',
      origin: 'local-build',
      digest: digest('9'),
    });
  });
});

describe('failures of the images (design section 8, rows "images")', () => {
  const failureOf = (outcome: StepOutcome) =>
    outcome.kind === 'failed' ? outcome.failure : undefined;

  it('a digest mismatch of the stack is a configuration error and is not retried', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('integrity', 'mismatch'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'digest-mismatch',
      failureClass: 'CHALLENGE_CONFIG',
      retry: 'no',
    });
  });

  it('a mismatch is never substituted, even in development: it is a configuration error', async () => {
    const t = setup({ substitute: true });
    t.engine.script(MAVEN, new PortError('integrity', 'mismatch'));
    expect(failureOf(await t.run())?.reason).toBe('digest-mismatch');
    expect(t.engine.pulls).not.toContain(EXAMPLE_MAVEN);
  });

  it('a SQL runner image that does not exist is a configuration error', async () => {
    const sql = `registro.example.invalid/aulaquest/sandbox-sql-h2@${digest('9')}`;
    const stack = parseStack({
      schemaVersion: 1,
      toolchains: [],
      runnerImages: [{ name: 'sql', image: sql }],
    });
    if (!stack.ok) throw new Error('the fixture stack must be valid');
    const t = setup();
    t.engine.script(sql, new PortError('not-found', 'manifest unknown'));

    expect(failureOf(await t.run(context(stack.value)))).toEqual({
      reason: 'image-not-found',
      failureClass: 'CHALLENGE_CONFIG',
      retry: 'no',
    });
  });

  it('an image that does not exist is a configuration error when no substitute is allowed', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('not-found', 'manifest unknown'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'image-not-found',
      failureClass: 'CHALLENGE_CONFIG',
      retry: 'no',
    });
  });

  it('an unreachable registry is retryable and asks the student to check the connection', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('network', 'no such host'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'network',
      failureClass: 'CHECK_CONNECTION',
      retry: 'yes',
    });
  });

  it('a slow pull offers retry without blaming the connection', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('timeout', 'slow'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'pull-timeout',
      failureClass: 'RETRY_LATER',
      retry: 'yes',
    });
  });

  it('a throttling registry is retryable and its Retry-After is carried to the backoff', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('rate-limited', '429', { retryAfterSec: 45 }));
    expect(failureOf(await t.run())).toEqual({
      reason: 'registry-unavailable',
      failureClass: 'RETRY_LATER',
      retry: 'yes',
      retryAfterSec: 45,
    });
  });

  it('a full disk asks to free space and is not retried automatically', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('disk-full', 'no space left on device'));
    const failure = failureOf(await t.run());
    if (failure === undefined) throw new Error('expected a failed step');
    expect(failure).toMatchObject({
      reason: 'disk-full',
      failureClass: 'FREE_DISK',
      retry: 'no',
    });
    // The pull ran out of disk: the message can name the measured disk and what was needed.
    expect(failure.disk?.freeBytes).toBe(100 * GIB);
    expect(failure.disk?.requiredBytes).toBeGreaterThan(0);
    expect(t.engine.pulls).toContain(MAVEN);
  });

  it('a daemon that stops asks to start Docker', async () => {
    const t = setup();
    t.engine.breakWith(new PortError('unavailable', 'Cannot connect'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'daemon-unavailable',
      failureClass: 'START_DOCKER',
      retry: 'no',
    });
  });

  it('a Docker daemon that refuses this user asks for access, never retried (DSK-031)', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('permission', 'permission denied on docker.sock'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'docker-permission',
      failureClass: 'DOCKER_PERMISSION',
      retry: 'no',
    });
  });

  it('something unforeseen is a broken environment', async () => {
    const t = setup();
    t.engine.script(MAVEN, new PortError('unknown', 'who knows'));
    expect(failureOf(await t.run())).toEqual({
      reason: 'internal',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
  });

  it('a platform image that is missing or does not match is a broken installation, never the teacher', async () => {
    const missing = setup();
    missing.engine.script(IDE, new PortError('not-found', 'manifest unknown'));
    expect(failureOf(await missing.run())).toEqual({
      reason: 'environment-missing',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });

    const mismatch = setup();
    mismatch.engine.script(GATEWAY, new PortError('integrity', 'mismatch'));
    expect(failureOf(await mismatch.run())).toEqual({
      reason: 'digest-mismatch',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
  });

  it('a platform image that cannot be found is not replaced by the development substitution', async () => {
    const t = setup({ substitute: true });
    t.engine.script(PROXY, new PortError('not-found', 'manifest unknown'));
    expect(failureOf(await t.run())?.reason).toBe('environment-missing');
  });

  it('a missing SQL runner is not replaced by the development substitution', async () => {
    const sql = `registro.example.invalid/aulaquest/sandbox-sql-h2@${digest('9')}`;
    const stack = parseStack({
      schemaVersion: 1,
      toolchains: [],
      runnerImages: [{ name: 'sql', image: sql }],
    });
    if (!stack.ok) throw new Error('the fixture stack must be valid');
    const t = setup({ substitute: true });
    t.engine.script(sql, new PortError('not-found', 'manifest unknown'));

    expect(failureOf(await t.run(context(stack.value)))).toEqual({
      reason: 'image-not-found',
      failureClass: 'CHALLENGE_CONFIG',
      retry: 'no',
    });
    expect(t.engine.pulls).not.toContain(EXAMPLE_MAVEN);
  });

  it('cancelling stops the step, and the pulled images stay', async () => {
    const t = setup();
    t.engine.script(MAVEN, 'hold');
    const running = t.run();
    await t.engine.pullStarted(MAVEN);
    t.signal.abort();
    const outcome = await running;
    expect(failureOf(outcome)?.reason).toBe('cancelled');
    expect(t.engine.images.has(IDE)).toBe(true);
  });
});

describe('the development substitution of the stack (DSK-016)', () => {
  it('runs the example stack only when an image of the delivered stack does not exist, and says so', async () => {
    const t = setup({ substitute: true });
    t.engine.script(MAVEN, new PortError('not-found', 'manifest unknown'));
    const outcome = await t.run();
    expect(outcome.kind).toBe('done');
    if (outcome.kind !== 'done') return;
    expect(outcome.stack?.toolchains[0]?.image).toBe(EXAMPLE_MAVEN);
    expect(outcome.notice?.()).toMatch(/desarrollo/i);
    expect(outcome.notice?.()).toMatch(/stack de ejemplo/i);
    // What is reported is what actually runs: the example toolchain, not the delivered one.
    const toolchains = outcome.images?.filter((i) => i.role === 'toolchain');
    expect(toolchains?.map((i) => i.digest)).toEqual([digest('e')]);
    expect(outcome.images?.map((i) => i.reference)).not.toContain(MAVEN);
    // The platform images are still the ones that were ensured.
    expect(outcome.images?.some((i) => i.role === 'ide')).toBe(true);
  });

  it('does not substitute when every delivered image exists', async () => {
    const t = setup({ substitute: true });
    const outcome = await t.run();
    expect(outcome.kind === 'done' && outcome.stack).toBeFalsy();
    expect(t.engine.pulls).not.toContain(EXAMPLE_MAVEN);
  });

  it('substitutes for a service image that does not exist as well', async () => {
    const t = setup({ substitute: true });
    t.engine.script(POSTGRES, new PortError('not-found', 'manifest unknown'));
    const outcome = await t.run();
    expect(outcome.kind === 'done' && outcome.stack?.toolchains[0]?.image).toBe(EXAMPLE_MAVEN);
  });

  it('fails like any other image when the substitute cannot be had either', async () => {
    const t = setup({ substitute: true });
    t.engine.script(MAVEN, new PortError('not-found', 'manifest unknown'));
    t.engine.script(EXAMPLE_MAVEN, new PortError('network', 'no such host'));
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('network');
  });

  it('does not offer a second substitution when the example stack is the delivered one', async () => {
    const t = setup({ substitute: true });
    t.engine.script(EXAMPLE_MAVEN, new PortError('not-found', 'manifest unknown'));
    const outcome = await t.run(context(stackOf(EXAMPLE_MAVEN)));
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('image-not-found');
  });
});

describe('resolving the platform images', () => {
  it('a source that does not have its image (not built, stub lockfile) is a broken environment, and the developer is told', async () => {
    const t = setup({
      sources: {
        ide: {
          resolve: () =>
            Promise.reject(new PortError('not-found', 'The IDE image tpi-ide:dev is not built.')),
        },
      },
    });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure).toEqual({
      reason: 'environment-missing',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
    expect(t.warnings.join(' ')).toContain('tpi-ide:dev is not built');
    expect(t.engine.calls).toEqual([]);
  });

  it('a source whose engine does not answer asks to start Docker', async () => {
    const t = setup({
      sources: {
        editorGateway: {
          resolve: () => Promise.reject(new PortError('unavailable', 'docker not found')),
        },
      },
    });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('daemon-unavailable');
  });

  it('a source refused the Docker daemon asks for access (DSK-031)', async () => {
    const t = setup({
      sources: {
        editorGateway: {
          resolve: () => Promise.reject(new PortError('permission', 'permission denied')),
        },
      },
    });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure).toEqual({
      reason: 'docker-permission',
      failureClass: 'DOCKER_PERMISSION',
      retry: 'no',
    });
  });

  it('a build that failed is a broken environment', async () => {
    const t = setup({
      sources: {
        egressProxy: { resolve: () => Promise.reject(new PortError('unknown', 'Building failed')) },
      },
    });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('environment-missing');
  });

  it('a failure that is not a PortError is internal, and only its name is logged', async () => {
    const t = setup({
      sources: { ide: { resolve: () => Promise.reject(new TypeError('/home/student/secret')) } },
    });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('internal');
    expect(t.warnings.join(' ')).not.toContain('/home/student');
  });

  it('cancelling aborts every source (a development build in flight) and ends the step', async () => {
    const cancelled: string[] = [];
    const slow: ImageSourcePort = {
      resolve: () => new Promise<ResolvedImage>(() => undefined),
      cancel: () => cancelled.push('ide'),
    };
    const t = setup({
      sources: {
        ide: slow,
        editorGateway: { ...source(GATEWAY), cancel: () => cancelled.push('gateway') },
      },
    });
    const running = t.run();
    t.signal.abort();
    const outcome = await running;
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('cancelled');
    expect(cancelled.sort()).toEqual(['gateway', 'ide']);
  });
});
