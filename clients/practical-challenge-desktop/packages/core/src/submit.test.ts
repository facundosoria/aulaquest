import { submitSigningText, type SubmitRequestBody, type SubmitResponse } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { SessionEndedError, SessionTokenUnavailableError } from './errors';
import type { SecureStoragePort } from './ports/secure-storage';
import type { SessionApiResult } from './ports/session-api';
import type { SubmitRequest } from './ports/submit-api';
import { createServerClock } from './server-clock';
import {
  SUBMIT_MIN_TOKEN_VALIDITY_MS,
  createSubmit,
  createSubmitSigner,
  describeTooLargeFailure,
  type SubmitDeps,
} from './submit';
import { bareStatus, networkDown, problem, success } from './testing/fakes';

const PROOF: SubmitRequestBody = {
  sessionId: 'session-a',
  signedAt: '2026-10-16T12:00:00.000Z',
  signature: 'sig',
};

const FREEZE: SubmitResponse = {
  attemptId: '1001',
  submittedSha: 'a'.repeat(40),
  mode: 'MANUAL',
  frozenAt: '2026-10-09T12:00:00Z',
  alreadyFrozen: false,
  dispatchStatus: 'PARTIAL_PENDING',
};

function setup(
  reply: SessionApiResult<SubmitResponse> | (() => Promise<SessionApiResult<SubmitResponse>>),
  overrides: Partial<SubmitDeps> = {},
) {
  const calls: SubmitRequest[] = [];
  const asked: number[] = [];
  const order: string[] = [];
  const observed: number[] = [];
  const submit = createSubmit({
    api: {
      submit: (request) => {
        order.push('submit');
        calls.push(request);
        return typeof reply === 'function' ? reply() : Promise.resolve(reply);
      },
    },
    tokens: {
      token: (minValidityMs) => {
        order.push('token');
        asked.push(minValidityMs);
        return Promise.resolve('tok-1');
      },
    },
    attemptId: () => Promise.resolve('1001'),
    sessionId: () => Promise.resolve('session-a'),
    branch: () => Promise.resolve('main'),
    flushTelemetry: () => {
      order.push('flush');
      return Promise.resolve(true);
    },
    commitWorkingTree: () => {
      order.push('commit');
      return Promise.resolve({ kind: 'committed' });
    },
    pushAttempt: () => {
      order.push('push');
      return Promise.resolve(true);
    },
    proof: () => {
      order.push('sign');
      return Promise.resolve(PROOF);
    },
    observeServerTime: (serverDateMs) => {
      order.push('observe');
      observed.push(serverDateMs);
    },
    ...overrides,
  });
  return { submit, calls, asked, order, observed };
}

describe('Submit (CON-208)', () => {
  it('calls the route with the session token and the attempt of the session, and returns the freeze', async () => {
    const h = setup(success(FREEZE));

    await expect(h.submit.run()).resolves.toEqual({ kind: 'submitted', submission: FREEZE });
    expect(h.calls).toEqual([{ token: 'tok-1', attemptId: '1001', proof: PROOF }]);
    expect(h.asked).toEqual([SUBMIT_MIN_TOKEN_VALIDITY_MS]);
    expect(h.order).toEqual(['flush', 'commit', 'push', 'token', 'sign', 'submit']);
  });

  it('treats an already frozen attempt as a success', async () => {
    const repeated: SubmitResponse = {
      attemptId: FREEZE.attemptId,
      mode: FREEZE.mode,
      alreadyFrozen: true,
    };
    const h = setup(success(repeated));

    await expect(h.submit.run()).resolves.toEqual({ kind: 'submitted', submission: repeated });
    expect(h.order).toEqual(['flush', 'commit', 'push', 'token', 'sign', 'submit']);
  });

  it('fails closed when telemetry flush does not receive a receipt', async () => {
    const h = setup(success(FREEZE), {
      flushTelemetry: () => {
        h.order.push('flush');
        return Promise.resolve(false);
      },
    });

    const outcome = await h.submit.run();
    expect(outcome).toMatchObject({
      kind: 'failed',
      reason: 'telemetry-unavailable',
    });
    expect(outcome.kind === 'failed' ? outcome.message : '').toMatch(/evidencia/i);
    expect(h.order).toEqual(['flush']);
    expect(h.calls).toEqual([]);
  });

  it('fails closed when the Git proxy rejects the push', async () => {
    const h = setup(success(FREEZE), {
      pushAttempt: () => {
        h.order.push('push');
        return Promise.resolve(false);
      },
    });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'push-failed' });
    expect(h.order).toEqual(['flush', 'commit', 'push']);
    expect(h.calls).toEqual([]);
  });

  describe('automatic commit of the working tree', () => {
    it('continues to the push when the working tree was already clean', async () => {
      const h = setup(success(FREEZE), {
        commitWorkingTree: () => {
          h.order.push('commit');
          return Promise.resolve({ kind: 'clean' });
        },
      });

      await expect(h.submit.run()).resolves.toMatchObject({ kind: 'submitted' });
      expect(h.order).toEqual(['flush', 'commit', 'push', 'token', 'sign', 'submit']);
    });

    it('asks for the commit of the paired session', async () => {
      const sessions: string[] = [];
      const h = setup(success(FREEZE), {
        commitWorkingTree: (sessionId) => {
          sessions.push(sessionId);
          return Promise.resolve({ kind: 'committed' });
        },
      });

      await h.submit.run();
      expect(sessions).toEqual(['session-a']);
    });

    it.each([
      ['commit-failed', 'commit-failed'],
      ['too-large', 'too-large'],
      ['nested-repository', 'nested-repository'],
    ] as const)('stops before pushing on a %s outcome', async (failure, reason) => {
      const h = setup(success(FREEZE), {
        commitWorkingTree: () => {
          h.order.push('commit');
          return Promise.resolve({ kind: 'failed', reason: failure });
        },
      });

      const outcome = await h.submit.run();
      expect(outcome).toMatchObject({ kind: 'failed', reason });
      expect(h.order).toEqual(['flush', 'commit']);
      expect(h.calls).toEqual([]);
    });

    it('never submits a stale commit when the commit step throws', async () => {
      const h = setup(success(FREEZE), {
        commitWorkingTree: () => {
          h.order.push('commit');
          return Promise.reject(new Error('the container is gone'));
        },
      });

      await expect(h.submit.run()).resolves.toMatchObject({
        kind: 'failed',
        reason: 'commit-failed',
      });
      expect(h.order).toEqual(['flush', 'commit']);
    });

    it('commits once for a double click', async () => {
      let release: (value: { kind: 'committed' }) => void = () => undefined;
      let commits = 0;
      const h = setup(success(FREEZE), {
        commitWorkingTree: () => {
          commits += 1;
          return new Promise((resolve) => {
            release = resolve;
          });
        },
      });

      const first = h.submit.run();
      const second = h.submit.run();
      await new Promise((resolve) => setTimeout(resolve, 0));
      release({ kind: 'committed' });
      await Promise.all([first, second]);
      expect(commits).toBe(1);
    });

    it('explains every commit failure with actionable text that does not tell the student to commit', async () => {
      for (const failure of ['commit-failed', 'too-large', 'nested-repository'] as const) {
        const h = setup(success(FREEZE), {
          commitWorkingTree: () => Promise.resolve({ kind: 'failed', reason: failure }),
        });
        const outcome = await h.submit.run();
        const message = outcome.kind === 'failed' ? outcome.message : '';
        expect(message).not.toMatch(/git commit|git add|guard\S* tu trabajo con commit/i);
        expect(message.length).toBeGreaterThan(40);
      }
    });

    it('names the largest measured folders in a too-large student text, in every language', () => {
      for (const locale of ['es', 'en', 'pt'] as const) {
        const message = describeTooLargeFailure(['assets/', 'data/'], locale);
        expect(message).toContain('assets/');
        expect(message).toContain('data/');
        expect(message).not.toContain('{folders}');
      }
      // Sin carpetas medidas (un rechazo del servidor) queda el texto genérico de siempre.
      expect(describeTooLargeFailure(undefined, 'es')).not.toContain('assets/');
    });

    it('uses the measured folders of the automatic commit in the failed submit message', async () => {
      const h = setup(success(FREEZE), {
        commitWorkingTree: () =>
          Promise.resolve({
            kind: 'failed',
            reason: 'too-large',
            largestFolders: ['assets/', 'data/'],
          }),
      });
      const outcome = await h.submit.run();
      expect(outcome).toMatchObject({ kind: 'failed', reason: 'too-large' });
      const message = outcome.kind === 'failed' ? outcome.message : '';
      expect(message).toContain('assets/');
      expect(message).toContain('data/');
    });

    it('tells the student that a nested repository must be removed or converted', async () => {
      const h = setup(success(FREEZE), {
        commitWorkingTree: () => Promise.resolve({ kind: 'failed', reason: 'nested-repository' }),
      });
      const outcome = await h.submit.run();
      expect(outcome).toMatchObject({
        kind: 'failed',
        reason: 'nested-repository',
        message: expect.stringMatching(/repositorio de Git independiente.*\.git/s) as string,
      });
    });
  });

  it('accepts a Git proxy no-op as a successful push and then submits', async () => {
    const h = setup(success(FREEZE), {
      pushAttempt: () => {
        h.order.push('push');
        return Promise.resolve(true);
      },
    });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'submitted' });
    expect(h.order).toEqual(['flush', 'commit', 'push', 'token', 'sign', 'submit']);
  });

  it('does not call the server when the session does not know its attempt', async () => {
    const h = setup(success(FREEZE), { attemptId: () => Promise.resolve(undefined) });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'no-attempt' });
    expect(h.calls).toEqual([]);
  });

  it('reports a session that is over when the token cannot be handed out', async () => {
    const h = setup(success(FREEZE), {
      tokens: { token: () => Promise.reject(new SessionEndedError()) },
    });

    await expect(h.submit.run()).resolves.toMatchObject({
      kind: 'failed',
      reason: 'session-ended',
    });
    expect(h.calls).toEqual([]);
  });

  it('reports unavailable when the token cannot be renewed for now', async () => {
    const h = setup(success(FREEZE), {
      tokens: { token: () => Promise.reject(new SessionTokenUnavailableError()) },
    });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'unavailable' });
  });

  it.each([
    ['session-revoked', 401, 'session-ended'],
    ['session-expired', 401, 'session-ended'],
    ['session-token-invalid', 401, 'session-ended'],
    ['submission-head-unavailable', 409, 'nothing-to-submit'],
    ['submission-too-large', 413, 'too-large'],
    // Refusals the backend raises before it resolves the head or freezes anything.
    ['assessment-disabled', 503, 'unavailable'],
    ['assessment-not-configured', 503, 'unavailable'],
    ['provider-unavailable', 503, 'unavailable'],
    ['provider-rate-limited', 429, 'unavailable'],
    // The gateway fallback and its rate limit say nothing about the freeze.
    ['service-unavailable', 503, 'unconfirmed'],
    ['too-many-attempts', 429, 'unconfirmed'],
    ['something-new', 503, 'unconfirmed'],
    ['access-denied', 403, 'rejected'],
    ['unsupported-contract-version', 400, 'rejected'],
  ] as const)('maps the problem %s (%i) to %s', async (slug, status, reason) => {
    const h = setup(problem(slug, status));

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason });
  });

  it.each([401, 403])(
    'maps a %i without a known problem slug: 401 ends the session, anything else is rejected',
    async (status) => {
      const expected = status === 401 ? 'session-ended' : 'rejected';
      await expect(setup(bareStatus(status)).submit.run()).resolves.toMatchObject({
        reason: expected,
      });
      await expect(setup(problem('something-new', status)).submit.run()).resolves.toMatchObject({
        reason: expected,
      });
    },
  );

  it('does not claim nothing was submitted when the gateway fallback 503 follows a freeze', async () => {
    // The backend froze the attempt, then the upstream call failed and the gateway answered its own 503.
    let frozen = false;
    const h = setup(() => {
      frozen = true;
      return Promise.resolve(problem('service-unavailable', 503));
    });

    const outcome = await h.submit.run();

    expect(frozen).toBe(true);
    expect(outcome).toMatchObject({ kind: 'failed', reason: 'unconfirmed' });
    expect(outcome.kind === 'failed' && outcome.message).not.toMatch(/nothing was submitted/i);
    expect(outcome.kind === 'failed' && outcome.message).toMatch(/sin problema/i);
  });

  it.each([429, 500, 502, 503, 504])('maps a bodyless %i to unconfirmed', async (status) => {
    await expect(setup(bareStatus(status)).submit.run()).resolves.toMatchObject({
      reason: 'unconfirmed',
    });
  });

  it.each([500, 502, 504])(
    'maps a %i that is not a known refusal to unconfirmed: the freeze may have happened',
    async (status) => {
      const outcome = await setup(bareStatus(status)).submit.run();

      expect(outcome).toMatchObject({ kind: 'failed', reason: 'unconfirmed' });
      expect(outcome.kind === 'failed' && outcome.message).not.toMatch(/nothing was submitted/i);
      expect(outcome.kind === 'failed' && outcome.message).toMatch(/no pudo confirmar/i);
      expect(outcome.kind === 'failed' && outcome.message).toMatch(/sin problema/i);
    },
  );

  it('maps a network failure to unconfirmed and an unreadable answer to unexpected-answer', async () => {
    await expect(setup(networkDown).submit.run()).resolves.toMatchObject({
      reason: 'unconfirmed',
    });
    await expect(
      setup({ ok: false, error: { kind: 'invalid-response' } }).submit.run(),
    ).resolves.toMatchObject({ reason: 'unexpected-answer' });
  });

  it('never rejects: an adapter that throws is unconfirmed', async () => {
    const h = setup(() => Promise.reject(new Error('boom')));

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'unconfirmed' });
  });

  it('shares one request between calls made while it is in flight, and allows a new one after', async () => {
    let release: (result: SessionApiResult<SubmitResponse>) => void = () => undefined;
    const h = setup(
      () =>
        new Promise<SessionApiResult<SubmitResponse>>((resolve) => {
          release = resolve;
        }),
    );

    const first = h.submit.run();
    const second = h.submit.run();
    await Promise.resolve();
    await new Promise((resolve) => setTimeout(resolve, 0));
    release(success(FREEZE));

    await expect(Promise.all([first, second])).resolves.toEqual([
      { kind: 'submitted', submission: FREEZE },
      { kind: 'submitted', submission: FREEZE },
    ]);
    expect(h.calls).toHaveLength(1);

    const third = h.submit.run();
    await new Promise((resolve) => setTimeout(resolve, 0));
    release(success(FREEZE));
    await third;
    expect(h.calls).toHaveLength(2);
  });

  describe('in-flight deduplication is scoped to the session and the attempt', () => {
    function twoCalls() {
      const pending: ((result: SessionApiResult<SubmitResponse>) => void)[] = [];
      const identity = { sessionId: 'session-a', attemptId: '1001' };
      const h = setup(
        () =>
          new Promise<SessionApiResult<SubmitResponse>>((resolve) => {
            pending.push(resolve);
          }),
        {
          attemptId: () => Promise.resolve(identity.attemptId),
          sessionId: () => Promise.resolve(identity.sessionId),
        },
      );
      const settle = () => new Promise((resolve) => setTimeout(resolve, 0));
      return { h, pending, identity, settle };
    }

    it('does not share a pending request of attempt A with a call for attempt B', async () => {
      const { h, pending, identity, settle } = twoCalls();

      const first = h.submit.run();
      await settle();
      identity.sessionId = 'session-b';
      identity.attemptId = '2002';
      const second = h.submit.run();
      await settle();

      expect(h.calls.map((call) => call.attemptId)).toEqual(['1001', '2002']);
      pending[1]?.(success({ ...FREEZE, attemptId: '2002' }));
      pending[0]?.(success(FREEZE));
      await expect(first).resolves.toMatchObject({ submission: { attemptId: '1001' } });
      await expect(second).resolves.toMatchObject({ submission: { attemptId: '2002' } });
    });

    it('does not share a request between two sessions of the same attempt', async () => {
      const { h, pending, identity, settle } = twoCalls();

      const first = h.submit.run();
      await settle();
      identity.sessionId = 'session-b';
      const second = h.submit.run();
      await settle();

      expect(h.calls).toHaveLength(2);
      pending.forEach((resolve) => {
        resolve(success(FREEZE));
      });
      await Promise.all([first, second]);
    });

    it('still shares the request of one session and attempt', async () => {
      const { h, pending, settle } = twoCalls();

      const first = h.submit.run();
      const second = h.submit.run();
      await settle();

      expect(h.calls).toHaveLength(1);
      pending[0]?.(success(FREEZE));
      await expect(Promise.all([first, second])).resolves.toHaveLength(2);
    });
  });

  it('gives every failure a student-friendly message', async () => {
    const outcome = await setup(problem('submission-head-unavailable', 409)).submit.run();

    expect(outcome).toMatchObject({ kind: 'failed' });
    expect(outcome.kind === 'failed' && outcome.message).toMatch(/nada para entregar/i);
  });
});

describe('Submit: the delivery is refused before it starts (CON-208)', () => {
  it.each([
    ['session-revoked', 403],
    ['session-expired', 400],
    ['session-token-invalid', 403],
  ] as const)(
    'maps the session-ended problem %s (%i) to session-ended even without a 401',
    async (slug, status) => {
      await expect(setup(problem(slug, status)).submit.run()).resolves.toMatchObject({
        kind: 'failed',
        reason: 'session-ended',
      });
    },
  );

  it('fails closed with telemetry-unavailable when the flush throws', async () => {
    const h = setup(success(FREEZE), {
      flushTelemetry: () => {
        h.order.push('flush');
        return Promise.reject(new Error('the control channel is closed'));
      },
    });

    await expect(h.submit.run()).resolves.toMatchObject({
      kind: 'failed',
      reason: 'telemetry-unavailable',
    });
    expect(h.order).toEqual(['flush']);
    expect(h.calls).toEqual([]);
  });

  it('fails closed with push-failed when the Git proxy throws', async () => {
    const h = setup(success(FREEZE), {
      pushAttempt: () => {
        h.order.push('push');
        return Promise.reject(new Error('the git proxy is gone'));
      },
    });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'push-failed' });
    expect(h.order).toEqual(['flush', 'commit', 'push']);
    expect(h.calls).toEqual([]);
  });

  it.each([
    ['a blank branch', (): Promise<string | undefined> => Promise.resolve('   ')],
    ['no branch at all', (): Promise<string | undefined> => Promise.resolve(undefined)],
  ] as const)('delivers nothing when there is %s', async (_name, branch) => {
    const h = setup(success(FREEZE), { branch });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'no-attempt' });
    expect(h.order).toEqual([]);
    expect(h.calls).toEqual([]);
  });

  it('delivers nothing when the session is not the paired one', async () => {
    const h = setup(success(FREEZE), { sessionId: () => Promise.resolve(undefined) });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'no-attempt' });
    expect(h.calls).toEqual([]);
  });

  it('delivers nothing when the delivery branch cannot be read', async () => {
    const h = setup(success(FREEZE), { branch: () => Promise.reject(new Error('no repository')) });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'no-attempt' });
    expect(h.order).toEqual([]);
    expect(h.calls).toEqual([]);
  });
});

describe('Submit: device proof of the current session (S3-HU16)', () => {
  it('signs after the token is ready, so a renewal can correct the clock first', async () => {
    const h = setup(success(FREEZE));

    await h.submit.run();

    expect(h.order.indexOf('sign')).toBeGreaterThan(h.order.indexOf('token'));
    expect(h.calls[0]?.proof).toEqual(PROOF);
  });

  it('without the device key the session is over: nothing is sent', async () => {
    const h = setup(success(FREEZE), { proof: () => Promise.resolve(undefined) });

    await expect(h.submit.run()).resolves.toMatchObject({
      kind: 'failed',
      reason: 'session-ended',
    });
    expect(h.calls).toEqual([]);
  });

  it('a signing failure is "nothing was submitted, try again"', async () => {
    const h = setup(success(FREEZE), { proof: () => Promise.reject(new Error('keystore locked')) });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'unavailable' });
    expect(h.calls).toEqual([]);
  });

  it('a stale signature corrects the clock from the refusal and signs ONCE again', async () => {
    const serverDateMs = Date.parse('2026-10-16T12:10:00.000Z');
    const replies = [problem('signature-invalid', 401, { serverDateMs }), success(FREEZE)];
    const h = setup(() => Promise.resolve(replies.shift() ?? success(FREEZE)));

    await expect(h.submit.run()).resolves.toEqual({ kind: 'submitted', submission: FREEZE });
    expect(h.observed).toEqual([serverDateMs]);
    expect(h.order).toEqual([
      'flush',
      'commit',
      'push',
      'token',
      'sign',
      'submit',
      'observe',
      'sign',
      'submit',
    ]);
    // Same token: only the proof is signed again.
    expect(h.calls.map((call) => call.token)).toEqual(['tok-1', 'tok-1']);
  });

  it('a proof refused again with the server time is device-unverified, and nothing more is tried', async () => {
    const h = setup(problem('signature-invalid', 401, { serverDateMs: 1 }));

    const outcome = await h.submit.run();

    expect(outcome).toMatchObject({ kind: 'failed', reason: 'device-unverified' });
    expect(outcome.kind === 'failed' && outcome.message).toMatch(/fecha y la hora/i);
    expect(h.calls).toHaveLength(2);
  });

  it('signs again even when the refusal carries no Date, and a failing clock does not break it', async () => {
    const withoutDate = setup(problem('signature-invalid', 401));
    await expect(withoutDate.submit.run()).resolves.toMatchObject({ reason: 'device-unverified' });
    expect(withoutDate.observed).toEqual([]);
    expect(withoutDate.calls).toHaveLength(2);

    const replies = [problem('signature-invalid', 401, { serverDateMs: 1 }), success(FREEZE)];
    const throwing = setup(() => Promise.resolve(replies.shift() ?? success(FREEZE)), {
      observeServerTime: () => {
        throw new Error('clock unavailable');
      },
    });
    await expect(throwing.submit.run()).resolves.toMatchObject({ kind: 'submitted' });
  });

  it('a second proof that cannot be signed is "nothing was submitted, try again"', async () => {
    let signs = 0;
    const h = setup(problem('signature-invalid', 401, { serverDateMs: 1 }), {
      proof: () => {
        signs += 1;
        return signs === 1 ? Promise.resolve(PROOF) : Promise.reject(new Error('keystore locked'));
      },
    });

    await expect(h.submit.run()).resolves.toMatchObject({ kind: 'failed', reason: 'unavailable' });
    expect(h.calls).toHaveLength(1);
  });

  it('a device a newer pairing replaced ends its session', async () => {
    const h = setup(problem('session-revoked', 401));

    await expect(h.submit.run()).resolves.toMatchObject({
      kind: 'failed',
      reason: 'session-ended',
    });
  });
});

describe('createSubmitSigner (S3-HU16)', () => {
  const KEY = { publicKey: 'pub', privateKey: 'priv' };
  /** A server clock that knows the server's time is `serverNow`, on a computer 10 minutes behind. */
  function serverClockAt(serverNow: string) {
    const serverMs = Date.parse(serverNow);
    const clock = createServerClock({ nowMs: () => serverMs - 10 * 60_000, monotonicMs: () => 0 });
    // The `Date` header has one second resolution and the clock centres it: observe 500 ms earlier.
    clock.observe(serverMs - 500);
    return clock;
  }
  function signerOf(
    stored: { sessionId: string } | undefined,
    key: typeof KEY | undefined,
    signed: { key: string; text: string }[] = [],
  ) {
    return createSubmitSigner({
      storage: {
        getSession: () =>
          Promise.resolve(stored as Awaited<ReturnType<SecureStoragePort['getSession']>>),
        getDeviceKey: () => Promise.resolve(key),
      },
      crypto: {
        generateKeyPair: () => KEY,
        sign: (privateKey, text) => {
          signed.push({ key: privateKey, text });
          return 'sig-b64';
        },
      },
      serverClock: serverClockAt('2026-10-16T12:00:00.000Z'),
    });
  }

  it('signs the exact submit text with the device key and the server time', async () => {
    const signed: { key: string; text: string }[] = [];
    const sign = signerOf({ sessionId: 'session-a' }, KEY, signed);

    const proof = await sign('session-a');

    expect(proof).toEqual({
      sessionId: 'session-a',
      signedAt: '2026-10-16T12:00:00.000Z',
      signature: 'sig-b64',
    });
    expect(signed).toEqual([
      { key: 'priv', text: submitSigningText('session-a', '2026-10-16T12:00:00.000Z') },
    ]);
    expect(submitSigningText('s', 't')).toBe('tpi-assessment-submit\ns\nt');
  });

  it('gives nothing once the device key is gone', async () => {
    await expect(
      signerOf({ sessionId: 'session-a' }, undefined)('session-a'),
    ).resolves.toBeUndefined();
  });

  it('gives nothing when a new pairing replaced the session: its key belongs to another one', async () => {
    const signed: { key: string; text: string }[] = [];

    await expect(
      signerOf({ sessionId: 'session-b' }, KEY, signed)('session-a'),
    ).resolves.toBeUndefined();
    await expect(signerOf(undefined, KEY, signed)('session-a')).resolves.toBeUndefined();
    expect(signed).toEqual([]);
  });
});
