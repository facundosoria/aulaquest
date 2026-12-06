import { describe, expect, it, vi } from 'vitest';
import type {
  AuthoringFailure,
  AuthoringSessionInfo,
  ChallengeAuthoring,
  PublishProgress,
} from '@tpi/core';
import { createAuthoringController } from './authoring-controller';
import type { AuthoringView } from '../shared/ipc';

const SESSION: AuthoringSessionInfo = {
  role: 'PROFESSOR',
  expiresAt: '2026-10-03T13:00:00Z',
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
const SYNC = {
  commitSha: '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c',
  branch: 'challenge/motor-1',
  committedAt: '2026-10-03T12:00:05Z',
};
const SUMMARY = { files: 4, starterFiles: 1, publicCases: 1, privateCases: 1 };

function setup(options: { devEntry?: boolean; launch?: AuthoringFailure } = {}) {
  let session: AuthoringSessionInfo | undefined;
  const launch = vi.fn((): ReturnType<ChallengeAuthoring['launch']> => {
    if (options.launch !== undefined) {
      return Promise.resolve({ ok: false, error: options.launch });
    }
    session = SESSION;
    return Promise.resolve({ ok: true, value: SESSION });
  });
  const publish = vi.fn(
    (
      _input: unknown,
      onProgress?: (progress: PublishProgress) => void,
    ): ReturnType<ChallengeAuthoring['publish']> => {
      onProgress?.({ step: 'publishing', challengeId: 'motor-1' });
      return Promise.resolve({
        ok: true,
        value: { challengeId: 'motor-1', sync: SYNC, summary: SUMMARY },
      });
    },
  );
  const end = vi.fn(() => {
    session = undefined;
  });
  const fake: ChallengeAuthoring = { launch, session: () => session, publish, end };
  const controller = createAuthoringController({
    authoring: fake,
    devEntry: options.devEntry ?? true,
  });
  const seen: AuthoringView[] = [];
  controller.onChange((view) => seen.push(view));
  return {
    controller,
    launch,
    publish,
    end,
    seen,
    expire: () => {
      session = undefined;
    },
  };
}

describe('createAuthoringController: session', () => {
  it('starts with no session and tells whether the dev entry is available', () => {
    expect(setup().controller.view()).toEqual({ kind: 'none', devEntry: true });
    expect(setup({ devEntry: false }).controller.view()).toEqual({ kind: 'none', devEntry: false });
  });

  it('launch: publishes launching and then active with the Motor context, without the token', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');

    expect(t.launch).toHaveBeenCalledWith('DEVP-ST22');
    expect(t.seen).toEqual([
      { kind: 'launching' },
      {
        kind: 'active',
        role: 'PROFESSOR',
        expiresAt: SESSION.expiresAt,
        challenge: SESSION.challenge,
      },
    ]);
  });

  it('launch: a refused exchange is a failed view', async () => {
    const t = setup({ launch: { reason: 'problem', status: 404, slug: 'authoring-code-invalid' } });
    await t.controller.launch('DEVP-ST22');
    expect(t.controller.view()).toEqual({
      kind: 'failed',
      failure: { reason: 'problem', status: 404, slug: 'authoring-code-invalid' },
    });
  });

  it('rejectLink: shows a failure and exchanges nothing', () => {
    const t = setup();
    t.controller.rejectLink();
    expect(t.launch).not.toHaveBeenCalled();
    expect(t.controller.view()).toEqual({ kind: 'failed', failure: { reason: 'invalid-code' } });
  });

  it('startDev: uses the fixed mock code, and does nothing when the dev entry is off', async () => {
    const t = setup();
    expect((await t.controller.startDev()).kind).toBe('active');
    expect(t.launch).toHaveBeenCalledWith('DEVP-ST22');

    const off = setup({ devEntry: false });
    expect(await off.controller.startDev()).toEqual({ kind: 'none', devEntry: false });
    expect(off.launch).not.toHaveBeenCalled();
  });

  it('a session that expired goes back to none', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    t.expire();
    expect(t.controller.view()).toEqual({ kind: 'none', devEntry: true });
  });

  it('end: forgets the session and publishes none', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    expect(t.controller.end()).toEqual({ kind: 'none', devEntry: true });
    expect(t.end).toHaveBeenCalled();
  });

  it('onChange: the unsubscribe function stops the events', async () => {
    const t = setup();
    const listener = vi.fn();
    t.controller.onChange(listener)();
    await t.controller.launch('DEVP-ST22');
    expect(listener).not.toHaveBeenCalled();
  });
});

describe('createAuthoringController: publish', () => {
  it('returns the commit and the summary flat, and reports the single step', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    const progress: PublishProgress[] = [];
    t.controller.onPublishProgress((p) => progress.push(p));

    expect(await t.controller.publish({ content: {} })).toEqual({
      ok: true,
      challengeId: 'motor-1',
      commitSha: SYNC.commitSha,
      branch: SYNC.branch,
      committedAt: SYNC.committedAt,
      summary: SUMMARY,
    });
    expect(progress).toEqual([{ step: 'publishing', challengeId: 'motor-1' }]);
    expect(t.controller.view().kind).toBe('active');
  });

  it('a failure comes back as a value with its step', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    t.publish.mockResolvedValueOnce({
      ok: false,
      error: {
        failure: { reason: 'problem', status: 404, slug: 'challenge-not-found' },
        step: 'publish',
      },
    });
    expect(await t.controller.publish({})).toEqual({
      ok: false,
      failure: { reason: 'problem', status: 404, slug: 'challenge-not-found' },
      step: 'publish',
    });
    expect(t.controller.view().kind).toBe('active');

    t.publish.mockResolvedValueOnce({
      ok: false,
      error: { failure: { reason: 'invalid-input' }, step: 'validate' },
    });
    expect(await t.controller.publish({})).toEqual({
      ok: false,
      failure: { reason: 'invalid-input' },
      step: 'validate',
    });
  });

  it('a lost session leaves professor mode', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    t.publish.mockResolvedValueOnce({
      ok: false,
      error: { failure: { reason: 'session-expired' }, step: 'validate' },
    });
    await t.controller.publish({});
    expect(t.controller.view()).toEqual({ kind: 'none', devEntry: true });
  });

  it('onPublishProgress: the unsubscribe function stops the events', async () => {
    const t = setup();
    await t.controller.launch('DEVP-ST22');
    const listener = vi.fn();
    t.controller.onPublishProgress(listener)();
    await t.controller.publish({});
    expect(listener).not.toHaveBeenCalled();
  });
});
