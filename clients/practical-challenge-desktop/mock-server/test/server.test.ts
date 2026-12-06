import { createHash, createPublicKey, verify } from 'node:crypto';
import { afterEach, describe, expect, it } from 'vitest';
import { exchangeResponseFromWire, exchangeResponseSchema, parseStack } from '@tpi/contracts';
import javaNodeExchange from '../fixtures/exchange-response-java-node.json';
import { createHttpConsentText } from '../../apps/desktop/src/main/adapters/consent-http';
import { fixtures } from '../fixtures';
import { DEFAULT_ATTEMPT_ID, MOCK_MODES } from '../src/server';
import {
  BASE,
  type ExchangeBodyView,
  PRIVATE_SESSIONS,
  SESSIONS,
  exchangeView,
  http,
  newRawDevice,
  pairRaw,
  slugOf,
  startMock,
  stopAllMocks,
} from './support';

afterEach(stopAllMocks);

const CODES = `${BASE}/assessment/attempts/${DEFAULT_ATTEMPT_ID}/pairing-codes`;
const MIN = 60_000;

/** A clock the test can move. */
function movableClock() {
  const state = { now: Date.now() };
  return { clock: () => state.now, advance: (ms: number) => (state.now += ms) };
}

describe('pairing code issue (the web side, HU-01)', () => {
  it('issues {code, expiresAt, launchUri} with the unambiguous alphabet and no-store', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', CODES);

    expect(response.status).toBe(201);
    expect(response.headers.get('cache-control')).toBe('no-store');
    const body = response.json as { code: string; expires_at: string; launch_uri: string };
    expect(body.code).toMatch(
      /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{4}-[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{4}$/,
    );
    expect(body.launch_uri).toBe(`tpi-assessment://pair?code=${body.code}`);
    const ttl = Date.parse(body.expires_at) - Date.now();
    expect(ttl).toBeGreaterThan(4.9 * MIN);
    expect(ttl).toBeLessThanOrEqual(5 * MIN);
  });

  it('keeps one live code per attempt: a new one replaces the previous', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const first = (await http(mock, 'POST', CODES)).json as { code: string };
    await http(mock, 'POST', CODES);

    const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(first.code) });
    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe('pairing-code-invalid');
  });

  it('answers 403 access-denied for an unknown attempt, without telling it apart from a foreign one', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', `${BASE}/assessment/attempts/9999/pairing-codes`);
    expect(response.status).toBe(403);
    expect(slugOf(response)).toBe('access-denied');
  });

  it('refuses a submitted attempt and an ineligible environment, in that order', async () => {
    const mock = await startMock();
    await http(mock, 'POST', '/__mock/attempt', { body: { eligible: false } });
    expect(slugOf(await http(mock, 'POST', CODES))).toBe('environment-not-eligible');

    await http(mock, 'POST', '/__mock/attempt', { body: { state: 'SUBMITTED' } });
    expect(slugOf(await http(mock, 'POST', CODES))).toBe('attempt-not-active');
  });

  it('limits the codes of an attempt and tells when to come back', async () => {
    const mock = await startMock({ codeLimit: { max: 2, windowMs: 3_600_000 } });
    await http(mock, 'POST', CODES);
    await http(mock, 'POST', CODES);
    const response = await http(mock, 'POST', CODES);

    expect(response.status).toBe(429);
    expect(slugOf(response)).toBe('rate-limited');
    expect(Number(response.headers.get('retry-after'))).toBeGreaterThan(3000);
  });
});

describe('exchange: the shared fixtures decide the outcome', () => {
  it.each(fixtures.exchangeRequest.cases)('$file -> HTTP $mock.status $mock.slug', async (c) => {
    const mock = await startMock();
    const { code } = mock.issuePairingCode();
    const original = fixtures.exchangeRequest.bodies[c.file] as Record<string, unknown>;
    // The valid fixture needs a live code; the invalid ones must fail before the code matters.
    const body = c.file === 'exchange-request.valid.json' ? { ...original, code } : original;

    const response = await http(mock, 'POST', SESSIONS, { body });

    expect(response.status).toBe(c.mock.status);
    if (c.mock.slug !== undefined) {
      expect(slugOf(response)).toBe(c.mock.slug);
    }
  });

  it('never burns the code on a rejected request (validation, consent, contract)', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();
    const good = device.exchangeBody(code);

    await http(mock, 'POST', SESSIONS, { body: { ...good, install_id: 'nope' } });
    await http(mock, 'POST', SESSIONS, { body: { ...good, consent: undefined } });
    await http(mock, 'POST', SESSIONS, { body: good, headers: { 'X-Assessment-Contract': '2.0' } });

    const response = await http(mock, 'POST', SESSIONS, { body: good });
    expect(response.status).toBe(201);
  });
});

describe('exchange: the order of the checks', () => {
  it.each([undefined, '', 'abc', '2.0', '0.9'])(
    'refuses the contract version %j',
    async (version) => {
      const mock = await startMock();
      const device = newRawDevice();
      const response = await http(mock, 'POST', SESSIONS, {
        body: device.exchangeBody(mock.issuePairingCode().code),
        headers: { 'X-Assessment-Contract': version ?? '' },
      });
      expect(response.status).toBe(400);
      expect(slugOf(response)).toBe('unsupported-contract-version');
    },
  );

  it('accepts any minor of the supported major', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const response = await http(mock, 'POST', SESSIONS, {
      body: device.exchangeBody(mock.issuePairingCode().code),
      headers: { 'X-Assessment-Contract': '1.7' },
    });
    expect(response.status).toBe(201);
  });

  it('reads unreadable JSON as a malformed body, before anything else (Spring reads the body first)', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', SESSIONS, {
      rawBody: '{not json',
      headers: { 'X-Assessment-Contract': '' },
    });
    expect(response.status).toBe(400);
    expect(slugOf(response)).toBe('malformed-request-body');
  });

  it('reads an acceptedAt that is not an instant as a malformed body', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const body = device.exchangeBody(mock.issuePairingCode().code);
    const response = await http(mock, 'POST', SESSIONS, {
      body: { ...body, consent: { version: '2026-1', accepted_at: 'yesterday', text_hash: 'a' } },
    });
    expect(slugOf(response)).toBe('malformed-request-body');
  });

  it('answers consent-required (422) when the consent is missing, blank or in the future', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const base = device.exchangeBody(mock.issuePairingCode().code);
    const bad = [
      { ...base, consent: undefined },
      { ...base, consent: { version: '', accepted_at: new Date().toISOString(), text_hash: 'a' } },
      {
        ...base,
        consent: { version: '2026-1', accepted_at: new Date().toISOString(), text_hash: ' ' },
      },
      {
        ...base,
        consent: {
          version: '2026-1',
          accepted_at: new Date(Date.now() + 10 * MIN).toISOString(),
          text_hash: 'a',
        },
      },
    ];
    for (const body of bad) {
      const response = await http(mock, 'POST', SESSIONS, { body });
      expect(response.status).toBe(422);
      expect(slugOf(response)).toBe('consent-required');
    }
  });

  it('accepts a code typed without the dash and in lowercase', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();
    const typed = code.replace('-', '').toLowerCase();
    const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(typed) });
    expect(response.status).toBe(201);
  });

  it('answers the CON-205 body: JWT-shaped token, keyId, repo, stack, limits', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const response = await http(mock, 'POST', SESSIONS, {
      body: device.exchangeBody(mock.issuePairingCode().code),
    });

    expect(response.status).toBe(201);
    expect(response.headers.get('cache-control')).toBe('no-store');
    const body = exchangeView(response) as ExchangeBodyView;
    expect(body['sessionToken']).toMatch(/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
    expect(body['keyId']).toMatch(/^[0-9a-f]{64}$/);
    expect(body['heartbeatIntervalSec']).toBe(20);
    expect(body['repo'].branch).toBe('main');
    expect(body['repo'].url).toBe(
      `${mock.baseUrl()}/api/practical-challenge/assessment/git/${body['sessionId']}/repo.git`,
    );
    expect(body['aiPolicy']).toBe('SOCRATIC_TUTOR');
    expect(body['limits']).toEqual({
      maxBatchBytes: 1_048_576,
      maxEventsPerBatch: 500,
      maxPayloadBytes: 262_144,
      flushGraceSec: 600,
    });
    expect(body.stack.toolchains[0]?.alias).toBe('maven');
    expect(Date.parse(body['expiresAt'])).toBeLessThanOrEqual(Date.now() + 30 * MIN);
  });

  it('delivers aiPolicy NONE when configured via server options or attempt scenario', async () => {
    const mock = await startMock({ aiPolicy: 'NONE' });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const body = exchangeView(response) as ExchangeBodyView;
    expect(body['aiPolicy']).toBe('NONE');

    // Also support overriding aiPolicy per attempt via control endpoint
    await http(mock, 'POST', '/__mock/attempt', {
      body: { attemptId: 'attempt-tutor-disabled', aiPolicy: 'NONE' },
    });
    const code = mock.issuePairingCode('attempt-tutor-disabled').code;
    const secondResponse = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(code),
    });
    expect((exchangeView(secondResponse) as ExchangeBodyView)['aiPolicy']).toBe('NONE');
  });

  it('delivers the stack as the snake_case object of the wire, with the example digest by default', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const wire = response.json as { stack: Record<string, unknown>; attempt_id?: string };
    expect(wire.stack['schema_version']).toBe(1);
    expect(JSON.stringify(wire.stack)).toContain(
      'maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320',
    );
    expect(JSON.stringify(wire.stack)).not.toContain('memoryMb');
    // The backend may not deploy the attempt fields yet (design D8), so the mock omits them by default.
    expect(wire).not.toHaveProperty('attempt_id');
    expect(wire).not.toHaveProperty('attempt_deadline');
  });

  it('can deliver the placeholder stack of the backend mock M4', async () => {
    const mock = await startMock({ stack: 'placeholder' });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const wire = response.json as { stack: { toolchains: { image: string }[] } };
    expect(wire.stack.toolchains[0]?.image).toBe(`maven@sha256:${'0123456789abcdef'.repeat(4)}`);
  });

  it('can deliver the Node example stack', async () => {
    const mock = await startMock({ stack: 'node' });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const wire = response.json as { stack: { toolchains: { alias: string; image: string }[] } };
    expect(wire.stack.toolchains.map((toolchain) => toolchain.alias)).toEqual(['node']);
    expect(wire.stack.toolchains[0]?.image).toMatch(/^node@sha256:[0-9a-f]{64}$/);
  });

  it('can deliver the composed Java and Node stack used by HU23-C', async () => {
    const mock = await startMock({ stack: 'composed' });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const wire = response.json as {
      stack: { toolchains: { alias: string }[]; services: unknown[]; ports: unknown[] };
    };
    expect(response.status).toBe(201);
    expect(wire.stack).toEqual(javaNodeExchange.stack);
    expect(wire.stack.toolchains.map((toolchain) => toolchain.alias)).toEqual(['maven', 'node']);
    expect(wire.stack.services).toEqual([]);
    expect(wire.stack.ports).toEqual([
      {
        name: 'frontend',
        container_port: 4200,
        host_port: 4200,
        protocol: 'tcp',
        toolchain: 'node',
      },
    ]);
    const exchange = exchangeResponseSchema.parse(exchangeResponseFromWire(response.json));
    expect(parseStack(exchange.stack).ok).toBe(true);
  });

  it('can deliver the attempt id when asked to', async () => {
    const mock = await startMock({ deliverAttemptId: true });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    expect((response.json as { attempt_id?: string }).attempt_id).toBe(DEFAULT_ATTEMPT_ID);
  });

  it('delivers the attempt deadline next to the attempt id, distinct from the token expiry', async () => {
    const mock = await startMock({ deliverAttemptId: true });
    const before = Date.now();
    await http(mock, 'POST', '/__mock/attempt', { body: { deadlineInMs: 3_600_000 } });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    const wire = response.json as { attempt_deadline?: string; expires_at: string };
    const deadlineMs = Date.parse(wire.attempt_deadline ?? '');
    expect(deadlineMs).toBeGreaterThanOrEqual(before + 3_600_000);
    expect(deadlineMs).toBeLessThan(before + 3_600_000 + 10_000);
    expect(wire.attempt_deadline).toBe(new Date(deadlineMs).toISOString());
    expect(wire.attempt_deadline).not.toBe(wire.expires_at);
  });

  it('answers 401 for unknown, malformed, used and expired codes alike', async () => {
    const t = movableClock();
    const mock = await startMock({ clock: t.clock });
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();
    await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    const expired = mock.issuePairingCode().code;
    // The first session is still active, so this also proves the code check runs first.
    t.advance(5 * MIN + 1);

    for (const attempt of ['ABCD-EFGH', '0000-1111', code, expired]) {
      const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(attempt) });
      expect(response.status, attempt).toBe(401);
      expect(slugOf(response)).toBe('pairing-code-invalid');
    }
  });

  it('refuses a second active session without burning the code, then accepts it after logout', async () => {
    const mock = await startMock();
    const first = await pairRaw(mock);
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();

    const refused = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    expect(refused.status).toBe(409);
    expect(slugOf(refused)).toBe('session-not-active');

    const signedAt = new Date().toISOString();
    await http(mock, 'POST', `${SESSIONS}/${first.sessionId}/logout`, {
      body: { signed_at: signedAt, signature: first.device.signLogout(first.sessionId, signedAt) },
    });
    const accepted = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    expect(accepted.status).toBe(201);
  });

  it('refuses an attempt that ended or is not eligible after the code was issued', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();
    await http(mock, 'POST', '/__mock/attempt', { body: { state: 'SUBMITTED' } });
    const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    expect(slugOf(response)).toBe('attempt-not-active');

    await http(mock, 'POST', '/__mock/attempt', {
      body: { state: 'IN_PROGRESS', eligible: false },
    });
    expect(slugOf(await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) }))).toBe(
      'environment-not-eligible',
    );
  });
});

describe('exchange: rate limit per source', () => {
  it('counts every request, right or wrong, and says when to come back', async () => {
    const t = movableClock();
    const mock = await startMock({ clock: t.clock, exchangeRateLimit: { max: 3, windowMs: MIN } });
    const device = newRawDevice();
    const wrong = device.exchangeBody('ABCD-EFGH');
    for (let i = 0; i < 3; i++) {
      expect((await http(mock, 'POST', SESSIONS, { body: wrong })).status).toBe(401);
    }

    const limited = await http(mock, 'POST', SESSIONS, { body: wrong });
    expect(limited.status).toBe(429);
    expect(slugOf(limited)).toBe('rate-limited');
    expect(limited.headers.get('retry-after')).toBe('60');

    t.advance(MIN + 1);
    expect((await http(mock, 'POST', SESSIONS, { body: wrong })).status).toBe(401);
  });

  it('does not count a refused request against the window', async () => {
    const t = movableClock();
    const mock = await startMock({ clock: t.clock, exchangeRateLimit: { max: 1, windowMs: MIN } });
    const body = newRawDevice().exchangeBody('ABCD-EFGH');
    await http(mock, 'POST', SESSIONS, { body });
    t.advance(30_000);
    const first = await http(mock, 'POST', SESSIONS, { body });
    t.advance(1_000);
    const second = await http(mock, 'POST', SESSIONS, { body });
    // Retry-After shrinks as time passes: the refused requests did not extend the window.
    expect(Number(second.headers.get('retry-after'))).toBeLessThan(
      Number(first.headers.get('retry-after')),
    );
  });

  it('tells sources apart by the rightmost X-Forwarded-For value', async () => {
    const mock = await startMock({ exchangeRateLimit: { max: 1, windowMs: MIN } });
    const body = newRawDevice().exchangeBody('ABCD-EFGH');
    const call = (xff: string) =>
      http(mock, 'POST', SESSIONS, { body, headers: { 'X-Forwarded-For': xff } });
    expect((await call('1.1.1.1')).status).toBe(401);
    expect((await call('1.1.1.1')).status).toBe(429);
    // The left side is forgeable: changing it does not change the source.
    expect((await call('9.9.9.9, 1.1.1.1')).status).toBe(429);
    expect((await call('2.2.2.2')).status).toBe(401);
  });
});

describe('problem+json', () => {
  it('has the CON-600 fields and the problem media type, and never echoes the input', async () => {
    const mock = await startMock();
    const secret = 'SUPER-SECRET-VALUE';
    const response = await http(mock, 'POST', SESSIONS, {
      body: { ...newRawDevice().exchangeBody('ABCD-EFGH'), install_id: secret },
    });

    expect(response.headers.get('content-type')).toBe('application/problem+json');
    expect(Object.keys(response.json ?? {}).sort()).toEqual([
      'detail',
      'error',
      'message',
      'status',
      'timestamp',
      'type',
    ]);
    expect(response.json?.['type']).toBe('https://tpi.utn.frc/errors/validation-error');
    expect(response.text).not.toContain(secret);
  });

  it('answers a problem for a route it does not know', async () => {
    const mock = await startMock();
    const missing = await http(mock, 'GET', `${BASE}/nothing`);
    expect(missing.status).toBe(404);
    expect(slugOf(missing)).toBe('not-found');
  });
});

describe('token filter (AssessmentTokenFilter)', () => {
  const ping = (
    mock: Awaited<ReturnType<typeof startMock>>,
    id: string,
    token?: string,
    query = '',
  ) =>
    http(mock, 'GET', `${PRIVATE_SESSIONS}/${id}/dev/ping${query}`, {
      headers: token === undefined ? {} : { Authorization: `Bearer ${token}` },
    });

  it('identifies the session behind a valid token', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await ping(mock, session.sessionId, session.token, '?scope=INGEST');
    expect(response.status).toBe(200);
    expect(response.json?.['sessionId']).toBe(session.sessionId);
  });

  it('answers session-token-invalid for a missing or unknown token', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    for (const token of [undefined, 'unknown-token', '']) {
      const response = await ping(mock, session.sessionId, token);
      expect(response.status).toBe(401);
      expect(slugOf(response)).toBe('session-token-invalid');
    }
  });

  it('does not expose private container routes under the old public prefix', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(mock, 'GET', `${SESSIONS}/${session.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${session.token}` },
    });
    expect(response.status).toBe(404);
  });

  it('ignores a token sent in the URL (CON-201)', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await ping(mock, session.sessionId, undefined, `?token=${session.token}`);
    expect(slugOf(response)).toBe('session-token-invalid');
  });

  it('answers access-denied when the token belongs to another session', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await ping(mock, '00000000-0000-4000-8000-000000000000', session.token);
    expect(response.status).toBe(403);
    expect(slugOf(response)).toBe('access-denied');
  });

  it('answers attempt-not-active on a scoped route once the attempt ended, but not on renewal', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/attempt', { body: { state: 'SUBMITTED' } });
    const response = await ping(mock, session.sessionId, session.token, '?scope=INGEST');
    expect(response.status).toBe(409);
    expect(slugOf(response)).toBe('attempt-not-active');
    // A route with no scope skips the attempt rule: a session may renew while its token lives.
    expect((await ping(mock, session.sessionId, session.token)).status).toBe(200);
  });

  it('answers 501 for the routes of other epics (ai, git): they are not part of this mock', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const headers = { Authorization: `Bearer ${session.token}` };
    const ai = await http(mock, 'POST', `${PRIVATE_SESSIONS}/${session.sessionId}/ai/messages`, {
      body: {},
      headers,
    });
    const git = await http(mock, 'POST', `${PRIVATE_SESSIONS}/${session.sessionId}/git/challenge`, {
      body: {},
      headers,
    });
    expect(ai.status).toBe(501);
    expect(git.status).toBe(501);
  });
});

describe('token renewal (SES-006)', () => {
  const refresh = (
    mock: Awaited<ReturnType<typeof startMock>>,
    session: { sessionId: string; token: string },
    body: unknown,
    headers: Record<string, string> = {},
  ) => http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, { body, headers });

  function signed(session: Awaited<ReturnType<typeof pairRaw>>, at: number) {
    const signedAt = new Date(at).toISOString();
    // The wire body of a renewal is snake_case.
    return {
      signed_at: signedAt,
      signature: session.device.signRefresh(session.sessionId, signedAt),
    };
  }

  it('renews with a real Ed25519 signature and returns a new JWT-shaped opaque token', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await refresh(mock, session, signed(session, Date.now()));

    expect(response.status).toBe(200);
    expect(response.headers.get('cache-control')).toBe('no-store');
    const body = response.json as { session_token: string; expires_at: string };
    expect(body.session_token).toMatch(/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
    expect(body.session_token).not.toBe(session.token);
  });

  it('keeps the old token working for 60 s, then fails it with session-token-invalid', async () => {
    const t = movableClock();
    const mock = await startMock({ clock: t.clock });
    const session = await pairRaw(mock);
    const renewed = await refresh(mock, session, signed(session, t.clock()));
    const next = (renewed.json as { session_token: string }).session_token;
    const ping = (token: string) =>
      http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
        headers: { Authorization: `Bearer ${token}` },
      });

    t.advance(59_000);
    expect((await ping(session.token)).status).toBe(200);
    expect((await ping(next)).status).toBe(200);
    t.advance(2_000);
    const late = await ping(session.token);
    expect(late.status).toBe(401);
    expect(slugOf(late)).toBe('session-token-invalid');
    expect((await ping(next)).status).toBe(200);
  });

  it('rejects a tampered signature and does NOT rotate the token', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const good = signed(session, Date.now());
    const flipped = Buffer.from(good.signature, 'base64');
    flipped[0] = (flipped[0] ?? 0) ^ 0xff;

    const response = await refresh(mock, session, {
      signed_at: good.signed_at,
      signature: flipped.toString('base64'),
    });
    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe('signature-invalid');

    // The token is untouched: the honest renewal still works with the original one.
    expect((await refresh(mock, session, signed(session, Date.now() + 1))).status).toBe(200);
  });

  it('rejects a signature made over another session, another time or by another key', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const at = new Date(Date.now()).toISOString();
    const other = newRawDevice();
    const forged = [
      session.device.signRefresh('00000000-0000-4000-8000-000000000000', at),
      session.device.signRefresh(session.sessionId, new Date(Date.now() + 1).toISOString()),
      other.signRefresh(session.sessionId, at),
    ];
    for (const signature of forged) {
      const response = await refresh(mock, session, { signed_at: at, signature });
      expect(slugOf(response)).toBe('signature-invalid');
    }
  });

  it('rejects a replayed renewal: signedAt must be later than the last one', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const request = signed(session, Date.now());
    const first = await refresh(mock, session, request);
    expect(first.status).toBe(200);
    const next = (first.json as { session_token: string }).session_token;

    const replay = await refresh(mock, { sessionId: session.sessionId, token: next }, request);
    expect(replay.status).toBe(401);
    expect(slugOf(replay)).toBe('signature-invalid');
    // A captured request cannot be replayed with the token of the overlap window either.
    const withOld = await refresh(mock, session, request);
    expect(slugOf(withOld)).toBe('signature-invalid');
  });

  it('rejects a signing time more than 2 minutes from the server clock, either way', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    for (const offset of [-3 * MIN, 3 * MIN]) {
      const response = await refresh(mock, session, signed(session, Date.now() + offset));
      expect(slugOf(response)).toBe('signature-invalid');
    }
    expect((await refresh(mock, session, signed(session, Date.now() + MIN))).status).toBe(200);
  });

  it('judges the signing time on the SERVER clock, not on the test clock', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/clock', { body: { offsetMs: 10 * MIN } });
    const stale = await refresh(mock, session, signed(session, Date.now()));
    expect(slugOf(stale)).toBe('signature-invalid');
    expect(Date.parse(stale.headers.get('date') ?? '')).toBeGreaterThan(Date.now() + 9 * MIN);
  });

  it('answers validation errors for missing fields and unreadable bodies', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const empty = await refresh(mock, session, {});
    expect(slugOf(empty)).toBe('validation-error');
    const noSignature = await refresh(mock, session, { signed_at: new Date().toISOString() });
    expect(slugOf(noSignature)).toBe('validation-error');
    const badInstant = await refresh(mock, session, {
      ...(fixtures.refreshRequest.badSignedAt as object),
    });
    expect(slugOf(badInstant)).toBe('validation-error');
    const garbage = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
      rawBody: 'nope',
    });
    expect(slugOf(garbage)).toBe('malformed-request-body');
  });

  it('requires the contract header on renewal, after the token is checked', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const request = signed(session, Date.now());
    const response = await refresh(mock, session, request, { 'X-Assessment-Contract': '9.0' });
    expect(slugOf(response)).toBe('unsupported-contract-version');
  });

  it('never extends the attempt: the new token is capped by deadline + flush grace', async () => {
    const mock = await startMock();
    await http(mock, 'POST', '/__mock/attempt', { body: { deadlineInMs: 5 * MIN } });
    const session = await pairRaw(mock);
    const response = await refresh(mock, session, signed(session, Date.now()));
    const expiresAt = Date.parse((response.json as { expires_at: string }).expires_at);
    expect(expiresAt).toBeLessThanOrEqual(Date.now() + 5 * MIN + 10 * MIN + 1000);
    expect(expiresAt).toBeLessThan(Date.now() + 30 * MIN);
  });

  it('renews an expired token when the signed device credential is valid', async () => {
    const t = movableClock();
    const mock = await startMock({ clock: t.clock, tokenTtlMs: 5 * MIN });
    const session = await pairRaw(mock);
    t.advance(5 * MIN + 1);
    const response = await refresh(mock, session, signed(session, t.clock()));
    expect(response.status).toBe(200);
    expect(response.json?.['session_token']).toEqual(expect.any(String));
    expect(response.json?.['session_token']).not.toBe(session.token);
  });

  it.each([
    ['revoked', 'session-revoked', 'session-token-invalid'],
    ['ended', 'session-expired', 'session-token-invalid'],
  ])('answers session-token-invalid when refreshing a %s session', async (_name, mode, slug) => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await http(mock, 'POST', '/__mock/mode', { body: { mode } });
    const response = await refresh(mock, session, signed(session, Date.now()));
    expect(response.status).toBe(401);
    expect(slugOf(response)).toBe(slug);
  });

  it('keeps a 30 minute token by default', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    expect(Date.parse(session.expiresAt) - Date.now()).toBeGreaterThan(29 * MIN);
  });
});

describe('signed logout and revocation', () => {
  it('accepts signed_at and a signature verified by the paired Ed25519 public key', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const signedAt = new Date().toISOString();
    const signature = session.device.signLogout(session.sessionId, signedAt);
    const logout = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/logout`, {
      body: { signed_at: signedAt, signature },
    });

    expect(logout.status).toBe(204);
    const publicKey = createPublicKey({
      key: Buffer.from(session.device.publicKey, 'base64'),
      format: 'der',
      type: 'spki',
    });
    const message = Buffer.from(`tpi-assessment-logout\n${session.sessionId}\n${signedAt}`, 'utf8');
    expect(verify(null, message, publicKey, Buffer.from(signature, 'base64'))).toBe(true);
  });

  it('requires logout signed_at to advance past the last renewal', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const signedAt = new Date().toISOString();
    const renewal = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
      body: {
        signed_at: signedAt,
        signature: session.device.signRefresh(session.sessionId, signedAt),
      },
    });
    expect(renewal.status).toBe(200);

    const replay = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/logout`, {
      body: {
        signed_at: signedAt,
        signature: session.device.signLogout(session.sessionId, signedAt),
      },
    });
    expect(slugOf(replay)).toBe('signature-invalid');

    const later = new Date(Date.parse(signedAt) + 1).toISOString();
    const accepted = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/logout`, {
      body: {
        signed_at: later,
        signature: session.device.signLogout(session.sessionId, later),
      },
    });
    expect(accepted.status).toBe(204);
  });

  it('revokes at once: every route then answers session-revoked', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const signedAt = new Date().toISOString();
    const logout = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/logout`, {
      body: {
        signed_at: signedAt,
        signature: session.device.signLogout(session.sessionId, signedAt),
      },
    });
    expect(logout.status).toBe(204);

    const after = await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${session.token}` },
    });
    expect(slugOf(after)).toBe('session-revoked');
    expect(mock.events().map((e) => e.type)).toContain('SESSION_REVOKED');
  });
});

describe('control endpoints (dev only)', () => {
  const setMode = (mock: Awaited<ReturnType<typeof startMock>>, body: unknown) =>
    http(mock, 'POST', '/__mock/mode', { body });

  it('mints a code and returns the link', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', '/__mock/pairing-code');
    expect(response.status).toBe(201);
    expect((response.json as { launchUri: string }).launchUri).toMatch(
      /^tpi-assessment:\/\/pair\?code=/,
    );
  });

  it('forces rate-limited with Retry-After for N requests, then recovers', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    await setMode(mock, { mode: 'rate-limited', retryAfterSec: 9, times: 2 });
    for (let i = 0; i < 2; i++) {
      const response = await http(mock, 'POST', SESSIONS, {
        body: device.exchangeBody(mock.issuePairingCode().code),
      });
      expect(response.status).toBe(429);
      expect(response.headers.get('retry-after')).toBe('9');
      expect(slugOf(response)).toBe('rate-limited');
      expect((response.json as { retry_after_seconds?: number }).retry_after_seconds).toBe(9);
    }
    const ok = await http(mock, 'POST', SESSIONS, {
      body: device.exchangeBody(mock.issuePairingCode().code),
    });
    expect(ok.status).toBe(201);
  });

  it.each([
    ['assessment-disabled', 503],
    ['app-version-unsupported', 426],
  ])('contract only: %s answers HTTP %i with its type', async (mode, status) => {
    const mock = await startMock();
    await setMode(mock, { mode });
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(mock.issuePairingCode().code),
    });
    expect(response.status).toBe(status);
    expect(slugOf(response)).toBe(mode);
  });

  it('assessment-disabled covers every public route but not the control endpoints', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'assessment-disabled', retryAfterSec: 30 });
    const ping = await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${session.token}` },
    });
    expect(ping.status).toBe(503);
    expect(ping.headers.get('retry-after')).toBe('30');
    const state = await http(mock, 'GET', '/__mock/state');
    expect(state.status).toBe(200);
    // The session is untouched while the flag is off: back to normal and it works again.
    await setMode(mock, { mode: 'normal' });
    expect(
      (
        await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
          headers: { Authorization: `Bearer ${session.token}` },
        })
      ).status,
    ).toBe(200);
  });

  it.each([
    ['session-revoked', 'session-revoked'],
    ['session-expired', 'session-expired'],
  ])('one-shot %s ends the live sessions', async (mode, slug) => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode });
    const response = await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${session.token}` },
    });
    expect(slugOf(response)).toBe(slug);
  });

  it('supersede revokes the active session of the attempt (SES-003)', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const response = await http(mock, 'POST', '/__mock/supersede');
    expect((response.json as { superseded: number }).superseded).toBe(1);
    const ping = await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
      headers: { Authorization: `Bearer ${session.token}` },
    });
    expect(slugOf(ping)).toBe('session-revoked');
    expect((ping.json as { revocation_reason?: string }).revocation_reason).toBe('SUPERSEDED');
    expect(mock.events().map((e) => e.type)).toContain('SESSION_SUPERSEDED');
  });

  it.each(MOCK_MODES)('accepts the listed mode %s', async (mode) => {
    const mock = await startMock();
    const response = await setMode(mock, { mode });
    expect(response.status).toBe(200);
  });

  describe('drop-after-effect: the request is applied but the answer is lost', () => {
    const MIN_TOKEN = /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/;

    it('exchange: spends the code and opens the session, but the client gets no answer', async () => {
      const mock = await startMock();
      const { code } = mock.issuePairingCode();
      const device = newRawDevice();
      expect((await setMode(mock, { mode: 'drop-after-effect', times: 1 })).json).toEqual({
        mode: 'drop-after-effect',
      });

      await expect(
        http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) }),
      ).rejects.toThrow();

      const state = (await http(mock, 'GET', '/__mock/state')).json as {
        mode: string;
        sessions: { state: string }[];
      };
      expect(state.mode).toBe('normal'); // `times: 1` is used up
      expect(state.sessions.map((s) => s.state)).toEqual(['ACTIVE']);
      // The single-use code is gone: nobody holds the session and the code cannot be replayed.
      const replay = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
      expect(slugOf(replay)).toBe('pairing-code-invalid');
      // The dropped request is in the log with no status (0): nothing was delivered.
      expect(mock.requests()).toContainEqual({
        method: 'POST',
        path: SESSIONS,
        status: 0,
      });
    });

    it('refresh: rotates the token, the old one stays valid for the 60 s overlap', async () => {
      const mock = await startMock();
      const session = await pairRaw(mock);
      await setMode(mock, { mode: 'drop-after-effect', times: 1 });
      const signedAt = new Date().toISOString();

      await expect(
        http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
          body: {
            signed_at: signedAt,
            signature: session.device.signRefresh(session.sessionId, signedAt),
          },
        }),
      ).rejects.toThrow();

      const state = (await http(mock, 'GET', '/__mock/state')).json as {
        sessions: { lastRefreshSignedAt: string | null }[];
      };
      expect(state.sessions[0]?.lastRefreshSignedAt).toBe(signedAt); // the renewal WAS applied
      // The client never saw the new token; the old one is still accepted...
      const ping = await http(mock, 'GET', `${PRIVATE_SESSIONS}/${session.sessionId}/dev/ping`, {
        headers: { Authorization: `Bearer ${session.token}` },
      });
      expect(ping.status).toBe(200);
      // ...and a retry of the SAME signedAt is a replay: the server has no idempotency.
      const same = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
        body: {
          signed_at: signedAt,
          signature: session.device.signRefresh(session.sessionId, signedAt),
        },
      });
      expect(slugOf(same)).toBe('signature-invalid');
      const later = new Date(Date.parse(signedAt) + 1).toISOString();
      const retry = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
        body: { signed_at: later, signature: session.device.signRefresh(session.sessionId, later) },
      });
      expect(retry.status).toBe(200);
      expect((retry.json as { session_token: string }).session_token).toMatch(MIN_TOKEN);
    });

    it('delay: applies the request and holds the answer past the client timeout', async () => {
      const mock = await startMock();
      const { code } = mock.issuePairingCode();
      await setMode(mock, { mode: 'drop-after-effect', drop: 'delay', holdMs: 5_000, times: 1 });

      await expect(
        fetch(`${mock.baseUrl()}${SESSIONS}`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'X-Assessment-Contract': '1.0' },
          body: JSON.stringify(newRawDevice().exchangeBody(code)),
          signal: AbortSignal.timeout(200),
        }),
      ).rejects.toThrow();

      const state = (await http(mock, 'GET', '/__mock/state')).json as {
        sessions: unknown[];
      };
      expect(state.sessions).toHaveLength(1);
    });

    it('only touches exchange and renewal, and stays on until normal without times', async () => {
      const mock = await startMock();
      await setMode(mock, { mode: 'drop-after-effect' });
      expect((await http(mock, 'GET', `${BASE}/public/ping`)).status).toBe(200);
      expect((await http(mock, 'POST', CODES)).status).toBe(201);
      const first = mock.issuePairingCode().code;
      await expect(
        http(mock, 'POST', SESSIONS, { body: newRawDevice().exchangeBody(first) }),
      ).rejects.toThrow();
      expect(((await http(mock, 'GET', '/__mock/state')).json as { mode: string }).mode).toBe(
        'drop-after-effect',
      );
    });

    it('rejects an unknown drop style', async () => {
      const mock = await startMock();
      expect((await setMode(mock, { mode: 'drop-after-effect', drop: 'teleport' })).status).toBe(
        400,
      );
    });
  });

  it('skews the server clock and reports it in the Date header', async () => {
    const mock = await startMock();
    await http(mock, 'POST', '/__mock/clock', { body: { offsetMs: 90_000 } });
    const response = await http(mock, 'GET', `${BASE}/public/ping`);
    const date = Date.parse(response.headers.get('date') ?? '');
    expect(date - Date.now()).toBeGreaterThan(88_000);
    expect(date - Date.now()).toBeLessThan(92_000);
  });

  it('rejects an unknown mode and a bad clock', async () => {
    const mock = await startMock();
    expect((await setMode(mock, { mode: 'chaos' })).status).toBe(400);
    expect((await http(mock, 'POST', '/__mock/clock', { body: { offsetMs: 'x' } })).status).toBe(
      400,
    );
  });

  it('never exposes a token or its hash in the inspected state, the events or the request log', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    const state = await http(mock, 'GET', '/__mock/state');
    const dump = JSON.stringify([state.json, mock.events(), mock.requests()]);
    expect(dump).not.toContain(session.token);
    expect(dump).not.toContain('tokenHash');
    expect(state.text).toContain(session.sessionId);
  });

  it('resets everything', async () => {
    const mock = await startMock();
    await pairRaw(mock);
    await http(mock, 'POST', '/__mock/reset');
    const state = await http(mock, 'GET', '/__mock/state');
    expect((state.json as { sessions: unknown[] }).sessions).toEqual([]);
  });

  it('can be switched off', async () => {
    const mock = await startMock({ control: false });
    expect((await http(mock, 'GET', '/__mock/state')).status).toBe(404);
  });

  it('answers the public ping the connectivity check of the app uses', async () => {
    const mock = await startMock();
    expect((await http(mock, 'GET', `${BASE}/public/ping`)).status).toBe(200);
  });

  it('records the session events of the activity record (M3)', async () => {
    const mock = await startMock();
    await pairRaw(mock);
    expect(mock.events().map((e) => e.type)).toEqual([
      'SESSION_CONSENT_RECORDED',
      'SESSION_STARTED',
    ]);
  });
});

describe('consent text (the public document the app shows before pairing)', () => {
  const CONSENT = `${BASE}/public/assessment/consent/current`;

  it('serves the current document with a hash that matches its text', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', CONSENT);
    expect(response.status).toBe(200);
    const body = response.json as { version: string; text: string; text_hash: string };
    expect(body.version).not.toBe('');
    expect(body.text).not.toBe('');
    expect(body.text_hash).toBe(createHash('sha256').update(body.text, 'utf8').digest('hex'));
  });

  it('serves the same document on every call, so acceptance cannot switch to another one', async () => {
    const mock = await startMock();
    const first = await http(mock, 'GET', CONSENT);
    const second = await http(mock, 'GET', CONSENT);
    expect(second.text).toBe(first.text);
  });

  it('is accepted by the real consent adapter of the app', async () => {
    const mock = await startMock();
    const document = await createHttpConsentText({ baseUrl: mock.baseUrl() }).current();
    expect(document.version).not.toBe('');
    expect(document.textHash).toMatch(/^[a-f0-9]{64}$/);
  });

  it('answers like the rest of the public family while assessments are disabled', async () => {
    const mock = await startMock();
    await http(mock, 'POST', '/__mock/mode', { body: { mode: 'assessment-disabled' } });
    const response = await http(mock, 'GET', CONSENT);
    expect(response.status).toBe(503);
    expect(slugOf(response)).toBe('assessment-disabled');
  });
});
