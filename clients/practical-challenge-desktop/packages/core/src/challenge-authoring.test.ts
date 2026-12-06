import type { AuthoringLaunchResponse, TemplateSyncResponse } from '@tpi/contracts';
import { authoringLaunchResponseFromWire } from '@tpi/contracts';
import { describe, expect, it, vi } from 'vitest';
import { fixtures } from '../../../mock-server/fixtures';
import { createChallengeAuthoring, type PublishProgress } from './challenge-authoring';
import type {
  ChallengeApiResult,
  ChallengeAuthoringApiPort,
} from './ports/challenge-authoring-api';

const NOW = Date.UTC(2026, 9, 3, 12, 0, 0);
const LATER = new Date(NOW + 3_600_000).toISOString();

const LAUNCH = authoringLaunchResponseFromWire(
  fixtures.authoringLaunchResponse.valid,
) as AuthoringLaunchResponse;

const launchOk = (
  overrides: Partial<AuthoringLaunchResponse> = {},
): ChallengeApiResult<AuthoringLaunchResponse> => ({
  ok: true,
  value: { ...LAUNCH, expiresAt: LATER, ...overrides },
});

const SYNC: TemplateSyncResponse = {
  commitSha: '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c',
  branch: 'challenge/motor-1',
  committedAt: '2026-10-03T12:00:05Z',
};

function setup(overrides: Partial<ChallengeAuthoringApiPort> = {}) {
  let now = NOW;
  const launch = vi.fn((): Promise<ChallengeApiResult<AuthoringLaunchResponse>> =>
    Promise.resolve(launchOk()),
  );
  const syncTemplate = vi.fn((): Promise<ChallengeApiResult<TemplateSyncResponse>> =>
    Promise.resolve({ ok: true, value: SYNC }),
  );
  const api: ChallengeAuthoringApiPort = { launch, syncTemplate, ...overrides };
  const authoring = createChallengeAuthoring({ api, nowMs: () => now });
  return {
    authoring,
    launch,
    syncTemplate,
    advance: (ms: number) => {
      now += ms;
    },
  };
}

const content = {
  statement: 'Read two integers and print their sum.',
  starterFiles: [{ path: 'Main.java', content: 'public class Main {}\n' }],
  publicCases: [{ name: 'small numbers', input: '1 2', expectedOutput: '3' }],
  privateCases: [{ name: 'negatives', input: '-5 2', expectedOutput: '-3' }],
};
const input = { content };

describe('launch (AUTH MOCK)', () => {
  it('stores the session and exposes the Motor context, never the token', async () => {
    const t = setup();
    const result = await t.authoring.launch('DEVP-ST22');

    const info = {
      role: 'PROFESSOR',
      expiresAt: LATER,
      challenge: {
        challengeId: 'motor-1',
        courseId: 'course-1',
        title: 'Sum of two numbers',
        difficulty: 'BASIC',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        language: 'JAVA',
        statement: 'Read two integers and print their sum.',
      },
    };
    expect(result).toEqual({ ok: true, value: info });
    expect(t.authoring.session()).toEqual(info);
    expect(JSON.stringify(t.authoring.session())).not.toContain('not-a-secret');
  });

  it('keeps the context without a statement when Motor sent none', async () => {
    const metadata = { ...LAUNCH.metadata };
    delete metadata.statement;
    const t = setup({ launch: () => Promise.resolve(launchOk({ metadata })) });
    await t.authoring.launch('DEVP-ST22');
    const challenge = t.authoring.session()?.challenge;
    expect(challenge).toBeDefined();
    expect(challenge && 'statement' in challenge).toBe(false);
  });

  it('refuses a malformed code without calling the API', async () => {
    const t = setup();
    expect(await t.authoring.launch('nope')).toEqual({
      ok: false,
      error: { reason: 'invalid-code' },
    });
    expect(t.launch).not.toHaveBeenCalled();
  });

  it('maps API failures to values', async () => {
    const t = setup({
      launch: () =>
        Promise.resolve({
          ok: false,
          error: { kind: 'problem', status: 404, slug: 'authoring-code-invalid', retryAfterSec: 3 },
        }),
    });
    expect(await t.authoring.launch('DEVP-ST22')).toEqual({
      ok: false,
      error: { reason: 'problem', status: 404, slug: 'authoring-code-invalid', retryAfterSec: 3 },
    });
    expect(t.authoring.session()).toBeUndefined();
  });

  it.each([
    [{ kind: 'network', timedOut: true } as const, { reason: 'network', timedOut: true }],
    [{ kind: 'invalid-response' } as const, { reason: 'invalid-response' }],
    [
      { kind: 'request-too-large', maxBytes: 5 } as const,
      { reason: 'request-too-large', maxBytes: 5 },
    ],
  ])('maps %j', async (error, expected) => {
    const t = setup({ launch: () => Promise.resolve({ ok: false, error }) });
    expect(await t.authoring.launch('DEVP-ST22')).toEqual({ ok: false, error: expected });
  });

  it('does not keep a session that is already expired', async () => {
    const t = setup({
      launch: () => Promise.resolve(launchOk({ expiresAt: new Date(NOW - 1).toISOString() })),
    });
    expect(await t.authoring.launch('DEVP-ST22')).toEqual({
      ok: false,
      error: { reason: 'session-expired' },
    });
  });
});

describe('publish: one step, only the template sync', () => {
  it('builds the template and syncs it to the challenge of the session', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    const progress: PublishProgress[] = [];

    const result = await t.authoring.publish(input, (p) => progress.push(p));

    expect(result).toEqual({
      ok: true,
      value: {
        challengeId: 'motor-1',
        sync: SYNC,
        summary: { files: 4, starterFiles: 1, publicCases: 1, privateCases: 1 },
      },
    });
    expect(progress).toEqual([{ step: 'publishing', challengeId: 'motor-1' }]);
    expect(t.syncTemplate).toHaveBeenCalledTimes(1);
    expect(t.syncTemplate).toHaveBeenCalledWith(
      { token: 'mock-authoring-session-token-not-a-secret' },
      'motor-1',
      {
        files: [
          { path: 'consigna.md', content: 'Read two integers and print their sum.\n' },
          { path: 'starter/Main.java', content: 'public class Main {}\n' },
          expect.objectContaining({ path: 'tests/public/small-numbers.json' }),
          expect.objectContaining({ path: 'tests/private/negatives.json' }),
        ],
      },
    );
  });

  it('the destination is the challenge of the session: the renderer cannot choose another', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    await t.authoring.publish({ content, challengeId: 'someone-elses' });
    expect(t.syncTemplate).toHaveBeenCalledWith(expect.anything(), 'motor-1', expect.anything());
  });

  it('needs a session', async () => {
    const t = setup();
    expect(await t.authoring.publish(input)).toEqual({
      ok: false,
      error: { failure: { reason: 'no-session' }, step: 'validate' },
    });
    expect(t.syncTemplate).not.toHaveBeenCalled();
  });

  it('re-validates what the renderer sent and calls nothing', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    expect(await t.authoring.publish({ content: { statement: 1 } })).toEqual({
      ok: false,
      error: { failure: { reason: 'invalid-input' }, step: 'validate' },
    });
    expect(await t.authoring.publish('nonsense')).toMatchObject({ ok: false });
    expect(t.syncTemplate).not.toHaveBeenCalled();
  });

  it('does not sync anything when the content cannot make a valid template (no public case)', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    const result = await t.authoring.publish({ content: { ...content, publicCases: [] } });
    expect(result).toEqual({
      ok: false,
      error: {
        failure: { reason: 'invalid-content', issues: ['public-case-missing'] },
        step: 'validate',
      },
    });
    expect(t.syncTemplate).not.toHaveBeenCalled();
  });

  it('a "challenge not found" from the backend is an error by slug, not a retry or a create', async () => {
    const t = setup({
      syncTemplate: () =>
        Promise.resolve({
          ok: false,
          error: { kind: 'problem', status: 404, slug: 'challenge-not-found' },
        }),
    });
    await t.authoring.launch('DEVP-ST22');
    expect(await t.authoring.publish(input)).toEqual({
      ok: false,
      error: {
        failure: { reason: 'problem', status: 404, slug: 'challenge-not-found' },
        step: 'publish',
      },
    });
  });

  it.each([
    [{ kind: 'network', timedOut: false } as const, { reason: 'network', timedOut: false }],
    [{ kind: 'invalid-response' } as const, { reason: 'invalid-response' }],
    [
      { kind: 'problem', status: 422, slug: 'template-incomplete', retryAfterSec: 2 } as const,
      { reason: 'problem', status: 422, slug: 'template-incomplete', retryAfterSec: 2 },
    ],
  ])('maps the sync failure %j', async (error, failure) => {
    const t = setup({ syncTemplate: () => Promise.resolve({ ok: false, error }) });
    await t.authoring.launch('DEVP-ST22');
    expect(await t.authoring.publish(input)).toEqual({
      ok: false,
      error: { failure, step: 'publish' },
    });
  });

  it('can publish again to the same challenge (a new commit)', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    expect((await t.authoring.publish(input)).ok).toBe(true);
    expect((await t.authoring.publish(input)).ok).toBe(true);
    expect(t.syncTemplate).toHaveBeenCalledTimes(2);
  });

  it('reports an expired session and stops sending', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    t.advance(3_600_001);
    expect(t.authoring.session()).toBeUndefined();
    expect(await t.authoring.publish(input)).toEqual({
      ok: false,
      error: { failure: { reason: 'session-expired' }, step: 'validate' },
    });
  });

  it('end() forgets the session', async () => {
    const t = setup();
    await t.authoring.launch('DEVP-ST22');
    t.authoring.end();
    expect(t.authoring.session()).toBeUndefined();
    expect(await t.authoring.publish(input)).toMatchObject({
      ok: false,
      error: { failure: { reason: 'no-session' } },
    });
  });
});
