import { describe, expect, it, vi } from 'vitest';
import { fixtures } from '../../../../../mock-server/fixtures';
import { SUBMIT_TIMEOUT_MS, createHttpSubmitApi } from './submit-api-http';

type FetchArgs = { url: string; init: RequestInit };

function fakeFetch(respond: (call: FetchArgs) => Response | Promise<Response>): {
  fetch: typeof fetch;
  calls: FetchArgs[];
} {
  const calls: FetchArgs[] = [];
  return {
    calls,
    fetch: (input: string | URL | Request, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
      const call = { url, init: init ?? {} };
      calls.push(call);
      return Promise.resolve(respond(call));
    },
  };
}

const json = (body: unknown, status = 200, headers: Record<string, string> = {}): Response =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });

const problemBody = (slug: string, status: number) => ({
  timestamp: '2026-10-09T12:00:00Z',
  status,
  error: 'x',
  message: 'm',
  type: `https://tpi.utn.frc/errors/${slug}`,
  detail: 'd',
});

const PROOF = {
  sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  signedAt: '2026-10-16T12:00:00.000Z',
  signature: 'c2ln',
} as const;

const REQUEST = { token: 'tok-secret', attemptId: '1001', proof: PROOF } as const;

describe('createHttpSubmitApi (CON-208)', () => {
  it('posts the device proof in snake_case to the submit path with the contract headers and the token', async () => {
    const f = fakeFetch(() => json(fixtures.submitResponse.valid));
    const api = createHttpSubmitApi({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      newRequestId: () => 'rid-1',
    });

    const result = await api.submit(REQUEST);

    const [call] = f.calls;
    expect(call?.url).toBe('http://gw/api/practical-challenge/assessment/attempts/1001/submit');
    expect(call?.init.method).toBe('POST');
    expect(JSON.parse(call?.init.body as string)).toEqual({
      session_id: PROOF.sessionId,
      signed_at: PROOF.signedAt,
      signature: PROOF.signature,
    });
    const headers = call?.init.headers as Record<string, string>;
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-1');
    expect(headers.Authorization).toBe('Bearer tok-secret');
    expect(headers['Content-Type']).toBe('application/json');
    expect(call?.init.redirect).toBe('error');
    expect(result).toEqual({
      ok: true,
      value: {
        attemptId: '1001',
        submittedSha: '0123456789abcdef0123456789abcdef01234567',
        mode: 'MANUAL',
        frozenAt: '2026-10-09T12:00:00Z',
        alreadyFrozen: false,
        dispatchStatus: 'PARTIAL_PENDING',
      },
    });
  });

  it('encodes the attempt id in the path', async () => {
    const f = fakeFetch(() => json(fixtures.submitResponse.valid));
    await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch }).submit({
      ...REQUEST,
      attemptId: 'a/b',
    });
    expect(f.calls[0]?.url).toContain('/attempts/a%2Fb/submit');
  });

  it('turns a problem+json answer into a value with the slug and status', async () => {
    const f = fakeFetch(() => json(problemBody('submission-head-unavailable', 409), 409));
    const result = await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch }).submit(
      REQUEST,
    );
    expect(result).toEqual({
      ok: false,
      error: { kind: 'problem', status: 409, slug: 'submission-head-unavailable' },
    });
  });

  it('keeps Retry-After on a 503', async () => {
    const f = fakeFetch(() =>
      json(problemBody('assessment-disabled', 503), 503, { 'Retry-After': '7' }),
    );
    const result = await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch }).submit(
      REQUEST,
    );
    expect(result).toMatchObject({
      ok: false,
      error: { status: 503, slug: 'assessment-disabled', retryAfterSec: 7 },
    });
  });

  it('reports a success body that does not match the contract as an invalid response', async () => {
    const f = fakeFetch(() => json({ attempt_id: '1001' }));
    const result = await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch }).submit(
      REQUEST,
    );
    expect(result).toEqual({ ok: false, error: { kind: 'invalid-response' } });
  });

  it('waits 30 s by default, longer than the 10 s of the other routes, and honours an override', async () => {
    const timeout = vi.spyOn(AbortSignal, 'timeout');
    try {
      const f = fakeFetch(() => json(fixtures.submitResponse.valid));
      await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch }).submit(REQUEST);
      await createHttpSubmitApi({ baseUrl: 'http://gw', fetch: f.fetch, timeoutMs: 5_000 }).submit(
        REQUEST,
      );
      expect(timeout.mock.calls.map(([ms]) => ms)).toEqual([SUBMIT_TIMEOUT_MS, 5_000]);
      expect(SUBMIT_TIMEOUT_MS).toBe(30_000);
    } finally {
      timeout.mockRestore();
    }
  });

  it('reports a network failure without throwing and never echoes the token', async () => {
    const api = createHttpSubmitApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new TypeError('connect ECONNREFUSED')),
    });
    const result = await api.submit(REQUEST);
    expect(result).toEqual({ ok: false, error: { kind: 'network', timedOut: false } });
    expect(JSON.stringify(result)).not.toContain('tok-secret');
  });
});
