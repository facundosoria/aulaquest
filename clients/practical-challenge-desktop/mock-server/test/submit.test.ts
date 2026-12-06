import { afterEach, describe, expect, it } from 'vitest';
import { submitPath, submitResponseFromWire, submitResponseSchema } from '@tpi/contracts';
import { createHttpSubmitApi } from '../../apps/desktop/src/main/adapters/submit-api-http';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import {
  http,
  mockState,
  newRawDevice,
  pairRaw,
  slugOf,
  startMock,
  stopAllMocks,
  type RawSession,
} from './support';

afterEach(stopAllMocks);

const SUBMIT = submitPath(DEFAULT_ATTEMPT_ID);
const tokenHeader = (token: string) => ({ Authorization: `Bearer ${token}` });
/** A submit the way the app sends it: the token and the device proof of its session (S3-HU16). */
const signed = (session: RawSession, body: Record<string, unknown> = {}) => ({
  headers: tokenHeader(session.token),
  body: { ...session.device.submitBody(session.sessionId), ...body },
});

describe('submit route (CON-208)', () => {
  it('freezes the attempt on the first call and answers the snake_case freeze', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);

    const response = await http(mock, 'POST', SUBMIT, signed(session));

    expect(response.status).toBe(200);
    expect(response.headers.get('cache-control')).toBe('no-store');
    const freeze = submitResponseSchema.parse(submitResponseFromWire(response.json));
    expect(freeze).toMatchObject({
      attemptId: DEFAULT_ATTEMPT_ID,
      mode: 'MANUAL',
      alreadyFrozen: false,
      dispatchStatus: 'PARTIAL_PENDING',
    });
    expect(freeze.submittedSha).toMatch(/^[0-9a-f]{40}$/);
    expect(response.json).toHaveProperty('already_frozen', false);
    expect(mock.events().filter((e) => e.type === 'ATTEMPT_FROZEN')).toHaveLength(1);
  });

  it('is idempotent: a repeat answers the same freeze, already_frozen and no second event', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const first = await http(mock, 'POST', SUBMIT, signed(session));
    const second = await http(mock, 'POST', SUBMIT, signed(session));

    expect(second.status).toBe(200);
    expect(second.json).toMatchObject({
      attempt_id: DEFAULT_ATTEMPT_ID,
      submitted_sha: first.json?.['submitted_sha'],
      frozen_at: first.json?.['frozen_at'],
      mode: 'MANUAL',
      already_frozen: true,
    });
    expect(second.json).not.toHaveProperty('dispatch_status');
    expect(mock.events().filter((e) => e.type === 'ATTEMPT_FROZEN')).toHaveLength(1);
  });

  it('ignores a client sha in the body: the sha is the server one', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(
      mock,
      'POST',
      SUBMIT,
      signed(session, { submitted_sha: 'f'.repeat(40) }),
    );

    expect(response.status).toBe(200);
    expect(response.json?.['submitted_sha']).not.toBe('f'.repeat(40));
  });

  it('answers 409 submission-head-unavailable when the delivery branch has no commit, and freezes nothing', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/attempt', {
      body: { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: false },
    });

    const refused = await http(mock, 'POST', SUBMIT, signed(session));
    expect(refused.status).toBe(409);
    expect(slugOf(refused)).toBe('submission-head-unavailable');
    expect(mock.events().map((e) => e.type)).not.toContain('ATTEMPT_FROZEN');

    await http(mock, 'POST', '/__mock/attempt', {
      body: { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: true },
    });
    const retried = await http(mock, 'POST', SUBMIT, signed(session));
    expect(retried.json).toHaveProperty('already_frozen', false);
  });

  it('runs the token filter first: no token is 401 session-token-invalid', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', SUBMIT);
    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe('session-token-invalid');
  });

  it('returns 404 for the old public submit route', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(
      mock,
      'POST',
      `/api/practical-challenge/public/assessment/attempts/${DEFAULT_ATTEMPT_ID}/submit`,
      signed(session),
    );
    expect(response.status).toBe(404);
    expect(slugOf(response)).toBe('not-found');
  });

  it('refuses an attempt that is not the one of the session with access-denied', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(mock, 'POST', submitPath('9999'), signed(session));
    expect(response.status).toBe(403);
    expect(slugOf(response)).toBe('access-denied');
  });

  it('needs the contract header', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(mock, 'POST', SUBMIT, {
      ...signed(session),
      headers: { ...tokenHeader(session.token), 'X-Assessment-Contract': '' },
    });
    expect(response.status).toBe(400);
    expect(slugOf(response)).toBe('unsupported-contract-version');
  });

  it('answers a revoked session with session-revoked', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/mode', { body: { mode: 'session-revoked' } });
    const response = await http(mock, 'POST', SUBMIT, signed(session));
    expect(slugOf(response)).toBe('session-revoked');
  });

  it('answers assessment-disabled with 503 and freezes nothing', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/mode', { body: { mode: 'assessment-disabled' } });
    const response = await http(mock, 'POST', SUBMIT, signed(session));
    expect(response.status).toBe(503);
    expect(slugOf(response)).toBe('assessment-disabled');
    expect((await mockState(mock)).events.map((e) => e.type)).not.toContain('ATTEMPT_FROZEN');
  });

  it('answers the stored freeze when the attempt was already submitted elsewhere', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/attempt', {
      body: { attemptId: DEFAULT_ATTEMPT_ID, state: 'SUBMITTED' },
    });
    const response = await http(mock, 'POST', SUBMIT, signed(session));
    expect(response.status).toBe(200);
    expect(response.json).toMatchObject({ already_frozen: true, mode: 'MANUAL' });
  });

  it('serves the real HTTP adapter of the app', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const api = createHttpSubmitApi({ baseUrl: mock.baseUrl() });
    const signedAt = new Date().toISOString();

    const result = await api.submit({
      token: session.token,
      attemptId: DEFAULT_ATTEMPT_ID,
      proof: {
        sessionId: session.sessionId,
        signedAt,
        signature: session.device.signSubmit(session.sessionId, signedAt),
      },
    });

    expect(result).toMatchObject({ ok: true, value: { alreadyFrozen: false, mode: 'MANUAL' } });
  });
});

describe('submit route: device proof of the current session (S3-HU16)', () => {
  it('refuses a submit without the proof with a validation error, and freezes nothing', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);

    const response = await http(mock, 'POST', SUBMIT, { headers: tokenHeader(session.token) });

    expect(response.status).toBe(400);
    expect(mock.events().map((e) => e.type)).not.toContain('ATTEMPT_FROZEN');
  });

  it('refuses a proof that names a session that is not one of the attempt with access-denied', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const other = '00000000-0000-4000-8000-000000000000';

    const response = await http(mock, 'POST', SUBMIT, {
      headers: tokenHeader(session.token),
      body: session.device.submitBody(other),
    });

    expect(response.status).toBe(403);
    expect(slugOf(response)).toBe('access-denied');
  });

  it('refuses a session id that is not a UUID with a validation error', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);

    const response = await http(mock, 'POST', SUBMIT, signed(session, { session_id: 'session-a' }));

    expect(response.status).toBe(400);
    expect(slugOf(response)).toBe('validation-error');
  });

  it('accepts the session id in any case, like the backend UUID', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const upper = session.sessionId.toUpperCase();
    const signedAt = new Date().toISOString();

    const response = await http(mock, 'POST', SUBMIT, {
      headers: tokenHeader(session.token),
      body: {
        session_id: upper,
        signed_at: signedAt,
        signature: session.device.signSubmit(session.sessionId, signedAt),
      },
    });

    expect(response.status).toBe(200);
  });

  /**
   * The case S3-HU16 exists for: the token is attempt-scoped, so a replaced device still
   * authenticates (as the current session) while its token lives. Only the proof refuses it.
   */
  it('refuses the device a newer pairing replaced, whose token still authenticates, by its proof', async () => {
    const mock = await startMock();
    const replaced = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/supersede', { body: { attemptId: DEFAULT_ATTEMPT_ID } });
    const current = await pairRaw(mock);

    // Its own session: refused with the reason it ended.
    const own = await http(mock, 'POST', SUBMIT, signed(replaced));
    expect(own.status).toBe(401);
    expect(slugOf(own)).toBe('session-revoked');
    expect(own.json).toHaveProperty('revocation_reason', 'SUPERSEDED');

    // Naming the current session does not help: it must be signed with the current device's key.
    const impersonating = await http(mock, 'POST', SUBMIT, {
      headers: tokenHeader(replaced.token),
      body: replaced.device.submitBody(current.sessionId),
    });
    expect(impersonating.status).toBe(401);
    expect(slugOf(impersonating)).toBe('signature-invalid');
    expect(mock.events().map((e) => e.type)).not.toContain('ATTEMPT_FROZEN');

    const fromCurrent = await http(mock, 'POST', SUBMIT, signed(current));
    expect(fromCurrent.status).toBe(200);
  });

  it('refuses a signature made with another key', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);

    const response = await http(mock, 'POST', SUBMIT, {
      headers: tokenHeader(session.token),
      body: newRawDevice().submitBody(session.sessionId),
    });

    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe('signature-invalid');
  });

  it('refuses a stale signature', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const stale = new Date(Date.now() - 5 * 60_000).toISOString();

    const response = await http(mock, 'POST', SUBMIT, {
      headers: tokenHeader(session.token),
      body: session.device.submitBody(session.sessionId, stale),
    });

    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe('signature-invalid');
    expect(mock.events().map((e) => e.type)).not.toContain('ATTEMPT_FROZEN');
  });
});
