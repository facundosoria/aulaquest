import { describe, expect, it } from 'vitest';
import { describeAppEvent } from './app-event-sinks';
import {
  buildAppQuitEvent,
  buildEnvDegradedEvent,
  buildEnvReportedEvent,
  buildIdeRestartedEvent,
  envReportHash,
  type EnvReportInput,
} from './environment-events';

const d = (char: string): `sha256:${string}` => `sha256:${char.repeat(64)}`;

const input = (overrides: Partial<EnvReportInput> = {}): EnvReportInput => ({
  appVersion: '1.2.3',
  os: 'Windows 10 (10.0.19045)',
  dockerVersion: '29.8.0',
  ide: { digest: d('c'), origin: 'registry' },
  toolchainImageDigests: [d('b'), d('a')],
  stackHash: '1'.repeat(64),
  ...overrides,
});

describe('buildEnvReportedEvent (CON-101)', () => {
  it('builds the event with the six fields of the contract and nothing else in the payload', () => {
    const result = buildEnvReportedEvent(input());
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value).toEqual({
      type: 'ENV_REPORTED',
      typeVersion: 1,
      source: 'APP',
      payload: {
        appVersion: '1.2.3',
        os: 'Windows 10 (10.0.19045)',
        dockerVersion: '29.8.0',
        ideImageDigest: d('c'),
        toolchainImageDigests: [d('a'), d('b')],
        stackHash: '1'.repeat(64),
      },
      annotations: { ideImageOrigin: 'registry' },
    });
    expect(Object.keys(result.value.payload).sort()).toEqual([
      'appVersion',
      'dockerVersion',
      'ideImageDigest',
      'os',
      'stackHash',
      'toolchainImageDigests',
    ]);
  });

  it('sorts the toolchain digests and drops duplicates, so the same environment reports the same payload', () => {
    const result = buildEnvReportedEvent(
      input({ toolchainImageDigests: [d('b'), d('a'), d('b'), d('a')] }),
    );
    expect(result.ok && result.value.payload.toolchainImageDigests).toEqual([d('a'), d('b')]);
  });

  it('accepts a stack without toolchains: the list is simply empty', () => {
    const result = buildEnvReportedEvent(input({ toolchainImageDigests: [] }));
    expect(result.ok && result.value.payload.toolchainImageDigests).toEqual([]);
  });

  it('keeps the origin of the IDE image next to the payload, never inside it', () => {
    const local = buildEnvReportedEvent(input({ ide: { digest: d('e'), origin: 'local-build' } }));
    expect(local.ok && local.value.annotations).toEqual({ ideImageOrigin: 'local-build' });
    expect(local.ok && JSON.stringify(local.value.payload)).not.toContain('local-build');
    expect(local.ok && Object.keys(local.value.payload)).not.toContain('ideImageOrigin');
  });

  it.each<[string, Partial<EnvReportInput>, string]>([
    [
      'an IDE digest that is not sha256:<64 hex>',
      { ide: { digest: 'sha256:abc', origin: 'registry' } },
      'ideImageDigest',
    ],
    [
      'an IDE digest in upper case',
      { ide: { digest: `sha256:${'A'.repeat(64)}` as never, origin: 'registry' } },
      'ideImageDigest',
    ],
    [
      'a toolchain digest without the prefix',
      { toolchainImageDigests: ['a'.repeat(64) as never] },
      'toolchainImageDigests[0]',
    ],
    ['a stack hash that is not 64 lowercase hex characters', { stackHash: 'XYZ' }, 'stackHash'],
    ['a stack hash in upper case', { stackHash: 'A'.repeat(64) }, 'stackHash'],
    ['an empty app version', { appVersion: ' ' }, 'appVersion'],
    ['an empty os', { os: '' }, 'os'],
    ['an empty docker version', { dockerVersion: '' }, 'dockerVersion'],
  ])('refuses %s', (_what, overrides, field) => {
    const result = buildEnvReportedEvent(input(overrides));
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.error.join(' ')).toContain(field);
  });

  it('reports every problem at once', () => {
    const result = buildEnvReportedEvent(input({ stackHash: 'x', appVersion: '' }));
    expect(!result.ok && result.error).toHaveLength(2);
  });
});

describe('envReportHash (the de-duplication key of DSK-019)', () => {
  it('hashes the JCS canonical text of the payload: sorted keys, no whitespace', () => {
    const texts: string[] = [];
    const result = buildEnvReportedEvent(input());
    if (!result.ok) throw new Error('the fixture must be valid');
    const hash = envReportHash(result.value.payload, (text) => {
      texts.push(text);
      return 'f'.repeat(64);
    });
    expect(hash).toBe('f'.repeat(64));
    // The text below was assembled by hand from RFC 8785 and hashed independently
    // (printf '%s' <text> | sha256sum = 6efbb68b29ee2cb4...), see the app test of the report step.
    expect(texts[0]).toBe(
      `{"appVersion":"1.2.3","dockerVersion":"29.8.0","ideImageDigest":"${d('c')}","os":"Windows 10 (10.0.19045)","stackHash":"${'1'.repeat(64)}","toolchainImageDigests":["${d('a')}","${d('b')}"]}`,
    );
  });
});

describe('buildEnvDegradedEvent (CON-111)', () => {
  it('carries the component, a short reason and when it was detected', () => {
    expect(
      buildEnvDegradedEvent({
        component: 'DOCKER',
        reason: 'daemon-unavailable',
        detectedAtMs: Date.UTC(2026, 9, 5, 10, 0, 0, 123),
      }),
    ).toEqual({
      type: 'ENV_DEGRADED',
      typeVersion: 1,
      source: 'APP',
      payload: {
        component: 'DOCKER',
        reason: 'daemon-unavailable',
        detectedAt: '2026-10-05T10:00:00.123Z',
      },
    });
  });
});

describe('buildAppQuitEvent (proposed, review F11)', () => {
  it('says when the student quit and whether an attempt or the setup was in progress', () => {
    expect(
      buildAppQuitEvent({ quitAtMs: Date.UTC(2026, 9, 5, 10, 0, 0, 0), during: 'attempt' }),
    ).toEqual({
      type: 'APP_QUIT',
      typeVersion: 1,
      source: 'APP',
      payload: { quitAt: '2026-10-05T10:00:00.000Z', during: 'attempt' },
    });
  });

  it('is described for the log with an allow-list of fields', () => {
    const line = describeAppEvent(buildAppQuitEvent({ quitAtMs: 0, during: 'setup' }));
    expect(line).toBe('APP_QUIT during=setup quitAt=1970-01-01T00:00:00.000Z');
  });
});

describe('buildIdeRestartedEvent (CON-111)', () => {
  it('carries both instants and the reason', () => {
    expect(
      buildIdeRestartedEvent({
        previousStartedAt: '2026-10-04T10:00:00.000Z',
        restartedAtMs: Date.UTC(2026, 9, 5, 10, 0, 0, 0),
        reason: 'APP_RESTART',
      }),
    ).toEqual({
      type: 'IDE_RESTARTED',
      typeVersion: 1,
      source: 'APP',
      payload: {
        previousStartedAt: '2026-10-04T10:00:00.000Z',
        restartedAt: '2026-10-05T10:00:00.000Z',
        reason: 'APP_RESTART',
      },
    });
  });

  it('omits the reason when there is none', () => {
    const event = buildIdeRestartedEvent({
      previousStartedAt: '2026-10-04T10:00:00.000Z',
      restartedAtMs: 0,
    });
    expect(event.payload).not.toHaveProperty('reason');
  });
});
