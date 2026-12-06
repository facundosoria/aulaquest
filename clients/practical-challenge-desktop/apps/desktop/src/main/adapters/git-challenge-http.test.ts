import { describe, expect, it } from 'vitest';
import { createHttpGitChallengeApi } from './git-challenge-http';

const BASE = 'http://gw';
const CREDENTIALS = { sessionId: 'session-1', token: 'secret-token' };

interface Call {
  readonly url: string;
  readonly init: RequestInit | undefined;
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function fakeFetch(answer: Response | (() => Response | Promise<Response>)) {
  const calls: Call[] = [];
  const fetchImpl: typeof fetch = (input, init) => {
    const url = input instanceof URL ? input.href : typeof input === 'string' ? input : input.url;
    calls.push({ url, init: init ?? undefined });
    return Promise.resolve(typeof answer === 'function' ? answer() : answer);
  };
  return { fetch: fetchImpl, calls };
}

describe('createHttpGitChallengeApi', () => {
  it('posts the private Git v2 challenge route with a Bearer token', async () => {
    const f = fakeFetch(
      json({ challenge_id: 'c-1', challenge: 'nonce', expires_at: '2026-10-06T12:01:00Z' }),
    );
    const api = createHttpGitChallengeApi({ baseUrl: BASE, fetch: f.fetch });
    const result = await api.challenge(CREDENTIALS);

    expect(result).toEqual({
      ok: true,
      value: { challengeId: 'c-1', challenge: 'nonce', expiresAt: '2026-10-06T12:01:00Z' },
    });
    expect(f.calls[0]?.url).toBe(
      'http://gw/api/practical-challenge/assessment/sessions/session-1/git/challenge',
    );
    const headers = new Headers(f.calls[0]?.init?.headers);
    expect(headers.get('Authorization')).toBe('Bearer secret-token');
    expect(headers.get('X-Assessment-Contract')).toBe('1.1');
    expect(f.calls[0]?.init?.method).toBe('POST');
    expect(f.calls[0]?.init?.redirect).toBe('error');
    // The token never travels in the URL or the body.
    expect(f.calls[0]?.url).not.toContain('secret-token');
    expect(f.calls[0]?.init?.body).toBeUndefined();
  });

  it('encodes the session id so a hostile id cannot add path segments', async () => {
    const f = fakeFetch(
      json({ challenge_id: 'c', challenge: 'x', expires_at: '2026-10-06T12:01:00Z' }),
    );
    const api = createHttpGitChallengeApi({ baseUrl: BASE, fetch: f.fetch });
    await api.challenge({ sessionId: '../evil', token: 't' });
    expect(f.calls[0]?.url).toContain('sessions/..%2Fevil/git/challenge');
    expect(f.calls[0]?.url).not.toContain('/../');
  });

  it('maps a problem answer to a problem value with its slug and Retry-After', async () => {
    const f = fakeFetch(
      new Response(JSON.stringify({ type: 'https://tpi.utn.frc/errors/device-proof-invalid' }), {
        status: 401,
        headers: { 'Content-Type': 'application/problem+json', 'Retry-After': '30' },
      }),
    );
    const api = createHttpGitChallengeApi({ baseUrl: BASE, fetch: f.fetch });
    expect(await api.challenge(CREDENTIALS)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 401, slug: 'device-proof-invalid', retryAfterSec: 30 },
    });
  });

  it('maps a malformed success body to invalid-response', async () => {
    const f = fakeFetch(json({ challenge_id: 'c' }));
    const api = createHttpGitChallengeApi({ baseUrl: BASE, fetch: f.fetch });
    expect(await api.challenge(CREDENTIALS)).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('maps a network failure and a timeout', async () => {
    const failing = createHttpGitChallengeApi({
      baseUrl: BASE,
      fetch: () => Promise.reject(new Error('offline')),
    });
    expect(await failing.challenge(CREDENTIALS)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: false },
    });
    const timeout = createHttpGitChallengeApi({
      baseUrl: BASE,
      fetch: () => Promise.reject(Object.assign(new Error('t'), { name: 'TimeoutError' })),
    });
    expect(await timeout.challenge(CREDENTIALS)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: true },
    });
  });
});
