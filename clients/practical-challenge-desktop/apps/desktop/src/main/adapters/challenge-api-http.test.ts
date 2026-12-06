import { describe, expect, it } from 'vitest';
import { AUTHORING_LIMITS } from '@tpi/contracts';
import { fixtures } from '../../../../../mock-server/fixtures';
import { createHttpChallengeApi } from './challenge-api-http';

type FetchArgs = { url: string; init: RequestInit };

const urlOf = (input: string | URL | Request): string =>
  typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;

function fakeFetch(respond: (call: FetchArgs) => Response | Promise<Response>): {
  fetch: typeof fetch;
  calls: FetchArgs[];
} {
  const calls: FetchArgs[] = [];
  return {
    calls,
    fetch: (input: string | URL | Request, init?: RequestInit) => {
      const call = { url: urlOf(input), init: init ?? {} };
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
  timestamp: '2026-10-03T12:00:00Z',
  status,
  error: 'x',
  message: 'm',
  type: `https://tpi.utn.frc/errors/${slug}`,
  detail: 'd',
});

type Api = ReturnType<typeof createHttpChallengeApi>;
const sync = fixtures.templateSyncRequest.valid as Parameters<Api['syncTemplate']>[2];

const syncResponseWire = fixtures.templateSyncResponse.valid as {
  commit_sha: string;
  branch: string;
  timestamp: string;
};
const syncResponse = {
  commitSha: syncResponseWire.commit_sha,
  branch: syncResponseWire.branch,
  committedAt: syncResponseWire.timestamp,
};

const launchResponseWire = fixtures.authoringLaunchResponse.valid as Record<string, unknown>;
const launchResponse = {
  authoringSessionToken: launchResponseWire['authoring_session_token'],
  expiresAt: launchResponseWire['expires_at'],
  role: launchResponseWire['role'],
  challengeId: launchResponseWire['challenge_id'],
  courseId: launchResponseWire['course_id'],
  metadata: launchResponseWire['metadata'],
};

describe('createHttpChallengeApi: syncTemplate (the only write of the app)', () => {
  it('posts the files to {base}{basePath}/challenges/{id}/template/sync with the authoring token', async () => {
    const f = fakeFetch(() => json(fixtures.templateSyncResponse.valid, 200));
    const api = createHttpChallengeApi({
      baseUrl: 'http://gw',
      basePath: '/api/x',
      fetch: f.fetch,
      newRequestId: () => 'rid-1',
    });

    const result = await api.syncTemplate({ token: 'tok' }, 'motor-1', sync);

    expect(result).toEqual({ ok: true, value: syncResponse });
    const [call] = f.calls;
    expect(call?.url).toBe('http://gw/api/x/challenges/motor-1/template/sync');
    expect(call?.init.method).toBe('POST');
    expect(call?.init.redirect).toBe('error');
    expect(call?.init.signal).toBeDefined();
    const headers = call?.init.headers as Record<string, string>;
    expect(headers['X-Authoring-Token']).toBe('tok');
    expect(headers.Authorization).toBeUndefined();
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-1');
    expect(headers['Content-Type']).toBe('application/json');
    expect(JSON.parse(call?.init.body as string)).toEqual(sync);
  });

  it('uses the default base path and escapes the id', async () => {
    const f = fakeFetch(() => json(fixtures.templateSyncResponse.valid));
    const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });
    await api.syncTemplate({ token: 't' }, 'motor 1/x', sync);
    expect(f.calls[0]?.url).toBe(
      'http://gw/api/practical-challenge/challenges/motor%201%2Fx/template/sync',
    );
  });

  it('refuses a response without commit_sha, branch or timestamp', async () => {
    const f = fakeFetch(() => json({ commit_sha: 'abc' }, 200));
    const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });
    expect(await api.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('turns the "incomplete content" and the "challenge not found" errors into values by slug', async () => {
    const incomplete = createHttpChallengeApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json(problemBody('template-incomplete', 422), 422, { 'Retry-After': '7' }),
      ).fetch,
    });
    expect(await incomplete.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 422, slug: 'template-incomplete', retryAfterSec: 7 },
    });

    const missing = createHttpChallengeApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('challenge-not-found', 404), 404)).fetch,
    });
    expect(await missing.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 404, slug: 'challenge-not-found' },
    });
  });

  it('reports a failure without a readable body by status alone', async () => {
    const f = fakeFetch(() => new Response('<html></html>', { status: 502 }));
    const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });
    expect(await api.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 502 },
    });
  });

  it('does not send a request above the size limit', async () => {
    const f = fakeFetch(() => json({}, 200));
    const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });
    const huge = {
      files: [{ path: 'consigna.md', content: 'é'.repeat(AUTHORING_LIMITS.maxRequestBytes) }],
    };
    expect(await api.syncTemplate({ token: 't' }, 'motor-1', huge)).toEqual({
      ok: false,
      error: { kind: 'request-too-large', maxBytes: AUTHORING_LIMITS.maxRequestBytes },
    });
    expect(f.calls).toHaveLength(0);
  });

  it('turns a network failure and a timeout into values', async () => {
    const down = createHttpChallengeApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new TypeError('fetch failed')),
    });
    expect(await down.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: false },
    });

    const slow = createHttpChallengeApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new DOMException('slow', 'TimeoutError')),
    });
    expect(await slow.syncTemplate({ token: 't' }, 'motor-1', sync)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: true },
    });
  });
});

describe('createHttpChallengeApi: launch (AUTH MOCK)', () => {
  it('posts the code without a token and returns the token with the Motor context', async () => {
    const f = fakeFetch(() => json(fixtures.authoringLaunchResponse.valid, 201));
    const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });

    const result = await api.launch({ code: 'DEVP-ST22' });

    expect(result).toEqual({ ok: true, value: launchResponse });
    expect(result.ok && result.value.challengeId).toBe('motor-1');
    expect(result.ok && result.value.metadata.title).toBe('Sum of two numbers');
    expect(f.calls[0]?.url).toBe('http://gw/api/practical-challenge/public/authoring/sessions');
    const headers = f.calls[0]?.init.headers as Record<string, string>;
    expect(headers['X-Authoring-Token']).toBeUndefined();
    expect(JSON.parse(f.calls[0]?.init.body as string)).toEqual({ code: 'DEVP-ST22' });
  });

  it('refuses a response with another role or without the Motor context', async () => {
    const valid = fixtures.authoringLaunchResponse.valid as Record<string, unknown>;
    for (const patch of [
      { role: 'STUDENT' },
      { challenge_id: undefined },
      { metadata: undefined },
    ]) {
      const f = fakeFetch(() => json({ ...valid, ...patch }, 201));
      const api = createHttpChallengeApi({ baseUrl: 'http://gw', fetch: f.fetch });
      expect(await api.launch({ code: 'DEVP-ST22' })).toEqual({
        ok: false,
        error: { kind: 'invalid-response' },
      });
    }
  });
});
