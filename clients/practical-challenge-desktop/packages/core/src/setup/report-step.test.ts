import { describe, expect, it } from 'vitest';
import { parseStack, type Digest } from '@tpi/contracts';
import { createCancellationToken } from '../cancellation';
import { createRecordingAppEventSink } from '../testing/app-event-fakes';
import { createFakeTime, exchangeResponse, flushPromises, storedSession } from '../testing/fakes';
import type { VerifiedImage } from './image-provisioner';
import { createReportStep, type ReportStepDeps } from './report-step';
import type { SetupContext, StepOutcome } from './types';

const d = (char: string): Digest => `sha256:${char.repeat(64)}`;
const SESSION = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';

const image = (
  role: VerifiedImage['role'],
  char: string,
  origin: VerifiedImage['origin'] = 'registry',
): VerifiedImage => ({
  reference: `repo-${role}@${d(char)}`,
  digest: d(char),
  role,
  origin,
  pulled: false,
});

const IMAGES: readonly VerifiedImage[] = [
  image('ide', 'c'),
  image('editor-gateway', 'd'),
  image('egress-proxy', 'e'),
  image('toolchain', 'b'),
  image('toolchain', 'a'),
  image('service', '9'),
];

type Overrides = { [K in keyof SetupContext]?: SetupContext[K] | undefined };

function context(overrides: Overrides = {}): SetupContext {
  const parsed = parseStack({ schemaVersion: 1 });
  if (!parsed.ok) throw new Error('the fixture stack must be valid');
  const stored = storedSession({ sessionId: SESSION });
  return {
    sessionId: SESSION,
    attempt: {
      key: `s-${SESSION}`,
      source: 'session-fallback',
      workspaceVolume: `tpi-ws-s-${SESSION}`,
    },
    repo: { url: stored.repo.url, branch: stored.repo.branch },
    stack: parsed.value,
    deliveredStack: parsed.value,
    stackWire: exchangeResponse().stackWire,
    stackHash: '1'.repeat(64),
    images: IMAGES,
    ...(Object.fromEntries(
      Object.entries(overrides).filter(([, value]) => value !== undefined),
    ) as Partial<SetupContext>),
  };
}

function setup(overrides: Partial<ReportStepDeps> = {}) {
  const events = createRecordingAppEventSink();
  const time = createFakeTime(Date.UTC(2026, 9, 5, 12, 0, 0));
  const warnings: string[] = [];
  const hashed: string[] = [];
  const known = new Map<string, string>();
  const step = createReportStep({
    events,
    appVersion: '1.2.3',
    os: 'Windows 10 (10.0.19045)',
    dockerVersion: () => Promise.resolve('29.8.0'),
    // A stable fake: the same text always hashes to the same value, like a real hash.
    hashText: (text) => {
      hashed.push(text);
      let hash = known.get(text);
      if (hash === undefined) {
        hash = `h${String(known.size + 1)}`.padEnd(64, '0');
        known.set(text, hash);
      }
      return hash;
    },
    now: () => time.clock.nowMs(),
    schedule: time.schedule,
    processStartedAtMs: Date.UTC(2026, 9, 5, 11, 0, 0),
    onWarning: (message) => warnings.push(message),
    ...overrides,
  });
  const run = (
    ctx: SetupContext = context(),
    signal = createCancellationToken(),
  ): Promise<StepOutcome> => step.run(ctx, { signal, onDetail: () => undefined });
  return { events, warnings, hashed, run, time };
}

describe('the report step (DSK-019)', () => {
  it('hands ENV_REPORTED to the sink with the verified digests of what runs and the stack hash', async () => {
    const t = setup();
    const outcome = await t.run();
    expect(t.events.ofType('ENV_REPORTED')).toEqual([
      {
        type: 'ENV_REPORTED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          appVersion: '1.2.3',
          os: 'Windows 10 (10.0.19045)',
          dockerVersion: '29.8.0',
          ideImageDigest: d('c'),
          // Toolchains only, sorted: the helper and service images are not toolchains.
          toolchainImageDigests: [d('a'), d('b')],
          stackHash: '1'.repeat(64),
        },
        annotations: { ideImageOrigin: 'registry' },
      },
    ]);
    expect(outcome.kind).toBe('done');
  });

  it('keeps the hash of what was handed so a repeated run does not hand it again', async () => {
    const t = setup();
    const first = await t.run();
    expect(first.kind === 'done' && first.reportedHash).toMatch(/^h1/);
    const second = await t.run(
      context({ reportedHash: first.kind === 'done' ? first.reportedHash : '' }),
    );
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
    expect(second.kind === 'done' && second.reportedHash).toBe(
      first.kind === 'done' ? first.reportedHash : '',
    );
  });

  it('does not let a supplied report hash suppress delivery in a fresh process', async () => {
    const firstProcess = setup();
    const first = await firstProcess.run();
    const nextProcess = setup();
    await nextProcess.run(
      context({ reportedHash: first.kind === 'done' ? first.reportedHash : '' }),
    );
    expect(nextProcess.events.ofType('ENV_REPORTED')).toHaveLength(1);
  });

  it('hands a new report when the images changed since the one that was handed', async () => {
    const t = setup();
    const outcome = await t.run();
    const changed = [...IMAGES.slice(0, 3), image('toolchain', 'f')];
    await t.run(
      context({
        images: changed,
        reportedHash: outcome.kind === 'done' ? outcome.reportedHash : '',
      }),
    );
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(2);
  });

  it('hashes the JCS canonical text of the payload, exactly what the de-duplication compares', async () => {
    const t = setup();
    await t.run();
    expect(t.hashed[0]).toBe(
      `{"appVersion":"1.2.3","dockerVersion":"29.8.0","ideImageDigest":"${d('c')}","os":"Windows 10 (10.0.19045)","stackHash":"${'1'.repeat(64)}","toolchainImageDigests":["${d('a')}","${d('b')}"]}`,
    );
  });

  it('is done even when the transport is not ready: the report waits in the queue and is not marked as handed', async () => {
    const t = setup();
    t.events.receipt = 'queued';
    const outcome = await t.run();
    expect(outcome.kind).toBe('done');
    expect(outcome.kind === 'done' && outcome.reportedHash).toBeUndefined();
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
  });

  it('does not queue the same report twice in a process while it is waiting for a transport', async () => {
    const t = setup();
    t.events.receipt = 'queued';
    await t.run();
    await t.run();
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
  });

  it('queues the same report again for another session', async () => {
    const t = setup();
    t.events.receipt = 'queued';
    await t.run();
    await t.run(context({ sessionId: 'another-session' }));
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(2);
  });

  it('fails softly when the sink rejects: the sequence reports it as skipped and goes on', async () => {
    const t = setup();
    t.events.failing = true;
    const outcome = await t.run();
    expect(outcome).toEqual({
      kind: 'failed',
      failure: { reason: 'sink-unavailable', failureClass: 'RETRY_LATER', retry: 'no' },
    });
    expect(t.warnings.join(' ')).toMatch(/sink/i);
  });

  it('fails softly when the engine version cannot be read', async () => {
    const t = setup({ dockerVersion: () => Promise.reject(new Error('docker is down')) });
    const outcome = await t.run();
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('docker-version-unavailable');
    expect(t.events.events).toEqual([]);
  });

  it('fails softly when the facts do not make a valid report (an image without a digest the contract accepts)', async () => {
    const t = setup();
    const outcome = await t.run(
      context({ images: [{ ...image('ide', 'c'), digest: 'sha256:short' }] }),
    );
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('invalid-report');
    expect(t.events.events).toEqual([]);
  });

  it('fails softly when the images step left nothing to report', async () => {
    const t = setup();
    const noIde = await t.run(context({ images: IMAGES.filter((i) => i.role !== 'ide') }));
    expect(noIde.kind === 'failed' && noIde.failure.reason).toBe('incomplete-facts');
    // A context the images step never touched has no `images` at all.
    const untouched = context();
    const none = await t.run(
      Object.fromEntries(
        Object.entries(untouched).filter(([key]) => key !== 'images'),
      ) as unknown as SetupContext,
    );
    expect(none.kind === 'failed' && none.failure.reason).toBe('incomplete-facts');
  });

  it('says so when the IDE digest is the id of a local build and not a registry digest', async () => {
    const t = setup({ allowLocalBuildOrigin: true });
    const outcome = await t.run(
      context({ images: [image('ide', 'c', 'local-build'), image('toolchain', 'a')] }),
    );
    expect(outcome.kind === 'done' && outcome.notice?.()).toMatch(/local/i);
    expect(t.events.ofType('ENV_REPORTED')[0]?.annotations.ideImageOrigin).toBe('local-build');
    // The payload itself is the contract's: nothing about the origin in it.
    expect(JSON.stringify(t.events.ofType('ENV_REPORTED')[0]?.payload)).not.toContain('local');
  });

  it('refuses to hand the id of a local build as the IDE digest unless it is a development build (H1)', async () => {
    const t = setup();
    const outcome = await t.run(
      context({ images: [image('ide', 'c', 'local-build'), image('toolchain', 'a')] }),
    );
    expect(outcome.kind === 'failed' && outcome.failure.reason).toBe('local-build-not-reportable');
    expect(outcome.kind === 'failed' && outcome.failure.failureClass).toBe('RETRY_LATER');
    expect(t.events.ofType('ENV_REPORTED')).toEqual([]);
    expect(t.warnings.join(' ')).toMatch(/local/i);
  });

  it('has no notice for a registry image', async () => {
    const t = setup();
    const outcome = await t.run();
    expect(outcome.kind === 'done' && outcome.notice).toBeUndefined();
  });
});

describe('a sink or a probe that never answers never blocks the setup (DSK-019, H6)', () => {
  it('counts a report the sink does not answer within 5 seconds as queued and carries on', async () => {
    const t = setup();
    t.events.hanging = true;
    const running = t.run();
    await flushPromises();
    t.time.advance(4999);
    t.time.advance(1);
    const outcome = await running;
    expect(outcome.kind).toBe('done');
    // Not handed: the hash is not recorded, so a later run may hand it again.
    expect(outcome.kind === 'done' && outcome.reportedHash).toBeUndefined();
    expect(t.warnings.join(' ')).toMatch(/did not answer/i);
  });

  it('does not queue the same report a second time after it timed out', async () => {
    const t = setup();
    t.events.hanging = true;
    const first = t.run();
    await flushPromises();
    t.time.advance(5000);
    await first;
    t.events.hanging = false;
    await t.run();
    expect(t.events.ofType('ENV_REPORTED')).toEqual([]);
  });

  it('spends one budget of 5 seconds on the whole step, not 5 seconds per call', async () => {
    const t = setup();
    t.events.hanging = true;
    const running = t.run(context({ previousIdeStartedAt: '2026-10-05T09:00:00.000Z' }));
    // IDE_RESTARTED and ENV_REPORTED both hang: one budget for the sink, so the step ends at 5 s.
    await flushPromises();
    t.time.advance(5000);
    const outcome = await running;
    expect(outcome.kind).toBe('done');
  });

  it('gives up on the Docker version probe after 5 seconds as a soft failure', async () => {
    const t = setup({ dockerVersion: () => new Promise<string>(() => undefined) });
    const running = t.run();
    await flushPromises();
    t.time.advance(5000);
    const outcome = await running;
    expect(outcome.kind === 'failed' && outcome.failure).toMatchObject({
      reason: 'docker-version-unavailable',
      failureClass: 'RETRY_LATER',
    });
    expect(t.events.ofType('ENV_REPORTED')).toEqual([]);
  });

  it('stops waiting as soon as the setup is cancelled', async () => {
    const t = setup();
    t.events.hanging = true;
    const signal = createCancellationToken();
    const running = t.run(context(), signal);
    signal.abort();
    const outcome = await running;
    expect(outcome.kind).toBe('failed');
  });
});

describe('IDE_RESTARTED (DSK-015)', () => {
  it('is handed first, with APP_RESTART, when the IDE of this attempt started in an earlier run of the app', async () => {
    const t = setup();
    await t.run(context({ previousIdeStartedAt: '2026-10-05T09:00:00.000Z' }));
    expect(t.events.events.map((e) => e.type)).toEqual(['IDE_RESTARTED', 'ENV_REPORTED']);
    expect(t.events.ofType('IDE_RESTARTED')[0]?.payload).toEqual({
      previousStartedAt: '2026-10-05T09:00:00.000Z',
      restartedAt: '2026-10-05T12:00:00.000Z',
      reason: 'APP_RESTART',
    });
  });

  it('says USER_RESTART when the IDE had started in this run of the app (the student prepared it again)', async () => {
    const t = setup();
    await t.run(context({ previousIdeStartedAt: '2026-10-05T11:30:00.000Z' }));
    expect(t.events.ofType('IDE_RESTARTED')[0]?.payload.reason).toBe('USER_RESTART');
  });

  it('is handed even when the same report was already handed: the IDE restarted all the same', async () => {
    const t = setup();
    const first = await t.run();
    await t.run(
      context({
        previousIdeStartedAt: '2026-10-05T11:30:00.000Z',
        reportedHash: first.kind === 'done' ? first.reportedHash : '',
      }),
    );
    expect(t.events.ofType('IDE_RESTARTED')).toHaveLength(1);
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
  });

  it('is not handed for a first start', async () => {
    const t = setup();
    await t.run();
    expect(t.events.ofType('IDE_RESTARTED')).toEqual([]);
  });

  it('is not handed when the earlier start cannot be read as an instant', async () => {
    const t = setup();
    await t.run(context({ previousIdeStartedAt: 'not a date' }));
    expect(t.events.ofType('IDE_RESTARTED')).toEqual([]);
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
  });

  it('never stops the report: a sink that rejects it only costs a warning', async () => {
    const t = setup();
    const original = t.events.append.bind(t.events);
    t.events.append = (event) =>
      event.type === 'IDE_RESTARTED' ? Promise.reject(new Error('nope')) : original(event);
    const outcome = await t.run(context({ previousIdeStartedAt: '2026-10-05T09:00:00.000Z' }));
    expect(outcome.kind).toBe('done');
    expect(t.events.ofType('ENV_REPORTED')).toHaveLength(1);
    expect(t.warnings.join(' ')).toMatch(/IDE_RESTARTED/);
  });
});
