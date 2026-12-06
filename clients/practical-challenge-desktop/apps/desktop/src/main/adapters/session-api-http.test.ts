import { describe, expect, it } from 'vitest';
import { exchangeRequestFromWire, exchangeRequestToWire } from '@tpi/contracts';
import { fixtures } from '../../../../../mock-server/fixtures';
import {
  createHttpSessionApi,
  createHttpSessionLifecycle,
  parseRetryAfter,
} from './session-api-http';

type FetchArgs = { url: string; init: RequestInit };

const urlOf = (input: string | URL | Request): string =>
  typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;

const bodyOf = (init: RequestInit | undefined): string =>
  typeof init?.body === 'string' ? init.body : '';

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

const validRequest = exchangeRequestFromWire(fixtures.exchangeRequest.valid) as Parameters<
  ReturnType<typeof createHttpSessionApi>['exchange']
>[0];

describe('createHttpSessionApi: exchange', () => {
  it('sends the CON-200 headers and the body, and no token', async () => {
    const f = fakeFetch(() => json(fixtures.exchangeResponse.valid, 201));
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      newRequestId: () => 'rid-1',
    });

    const result = await api.exchange(validRequest);

    expect(result.ok).toBe(true);
    const [call] = f.calls;
    expect(call?.url).toBe('http://gw/api/practical-challenge/public/assessment/sessions');
    expect(call?.init.method).toBe('POST');
    const headers = call?.init.headers as Record<string, string>;
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-1');
    expect(headers['Content-Type']).toBe('application/json');
    expect(headers.Authorization).toBeUndefined();
    expect(JSON.parse(bodyOf(call?.init))).toEqual(exchangeRequestToWire(validRequest));
  });

  it('never follows redirects and has a timeout', async () => {
    const f = fakeFetch(() => json(fixtures.exchangeResponse.valid, 201));
    await createHttpSessionApi({ baseUrl: 'http://gw', fetch: f.fetch }).exchange(validRequest);
    expect(f.calls[0]?.init.redirect).toBe('error');
    expect(f.calls[0]?.init.signal).toBeInstanceOf(AbortSignal);
  });

  it('keeps the HTTP Date header on success and on errors', async () => {
    const date = 'Fri, 03 Oct 2026 12:00:00 GMT';
    const ok = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(fixtures.exchangeResponse.valid, 201, { Date: date })).fetch,
    });
    const failed = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('consent-required', 422), 422, { Date: date })).fetch,
    });
    expect((await ok.exchange(validRequest)).serverDateMs).toBe(Date.UTC(2026, 9, 3, 12, 0, 0));
    expect((await failed.exchange(validRequest)).serverDateMs).toBe(Date.UTC(2026, 9, 3, 12, 0, 0));
  });

  it('branches on the problem type, not on the message', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('pairing-code-invalid', 401), 401)).fetch,
    });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 401, slug: 'pairing-code-invalid' },
    });
  });

  it('reads Retry-After on a rate limit', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('rate-limited', 429), 429, { 'Retry-After': '12' }))
        .fetch,
    });
    expect(await api.exchange(validRequest)).toMatchObject({
      ok: false,
      error: { slug: 'rate-limited', retryAfterSec: 12 },
    });
  });

  it('reports a status without slug when the body is not problem+json', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response('<html>Bad gateway</html>', { status: 502 })).fetch,
    });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 502 },
    });
  });

  it.each([
    [
      'nginx 413 HTML',
      () => new Response('<html><h1>413 Request Entity Too Large</h1></html>', { status: 413 }),
      413,
    ],
    ['empty 504', () => new Response(null, { status: 504 }), 504],
    [
      'HTML with a JSON content type',
      () =>
        new Response('<html>', { status: 502, headers: { 'Content-Type': 'application/json' } }),
      502,
    ],
    ['a JSON array', () => new Response('[1,2]', { status: 500 }), 500],
    ['a JSON body without type', () => new Response('{"error":"x"}', { status: 500 }), 500],
  ])('classifies %s by status without crashing the parser', async (_n, respond, status) => {
    const api = createHttpSessionApi({ baseUrl: 'http://gw', fetch: fakeFetch(respond).fetch });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status },
    });
  });

  it('reads the gateway problem types and Retry-After in both forms', async () => {
    const date = new Date(Date.now() + 90_000).toUTCString();
    const slow = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json(problemBody('service-unavailable', 503), 503, { 'Retry-After': date }),
      ).fetch,
    });
    const throttled = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json(problemBody('too-many-attempts', 429), 429, { 'Retry-After': '17' }),
      ).fetch,
    });
    const slowResult = await slow.exchange(validRequest);
    expect(slowResult).toMatchObject({
      ok: false,
      error: { status: 503, slug: 'service-unavailable' },
    });
    const waited = slowResult.ok
      ? 0
      : ((slowResult.error as { retryAfterSec?: number }).retryAfterSec ?? 0);
    expect(waited).toBeGreaterThanOrEqual(88);
    expect(waited).toBeLessThanOrEqual(91);
    expect(await throttled.exchange(validRequest)).toMatchObject({
      ok: false,
      error: { status: 429, slug: 'too-many-attempts', retryAfterSec: 17 },
    });
  });

  it('rejects a success body that does not match the contract', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(fixtures.exchangeResponse.missingToken, 201)).fetch,
    });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('turns a network failure and a timeout into values', async () => {
    const down = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new TypeError('fetch failed')),
    });
    expect(await down.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: false },
    });

    const slow = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new DOMException('The operation timed out', 'TimeoutError')),
    });
    expect(await slow.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: true },
    });
  });

  it('does not buffer an oversized error body', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response('x'.repeat(200_000), { status: 500 })).fetch,
    });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 500 },
    });
  });
});

describe('createHttpSessionApi: deadline-upload capability opt-in', () => {
  it('advertises nothing unless the runtime opts in', async () => {
    const f = fakeFetch(() => json(fixtures.exchangeResponse.valid, 201));
    await createHttpSessionApi({ baseUrl: 'http://gw', fetch: f.fetch }).exchange(validRequest);
    expect(JSON.parse(bodyOf(f.calls[0]?.init))).not.toHaveProperty('supports_deadline_upload');
  });

  it('advertises supports_deadline_upload when the runtime opts in', async () => {
    const f = fakeFetch(() => json(fixtures.exchangeResponse.valid, 201));
    await createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      supportsDeadlineUpload: true,
    }).exchange(validRequest);
    expect(JSON.parse(bodyOf(f.calls[0]?.init))).toMatchObject({ supports_deadline_upload: true });
  });
});

describe('createHttpSessionApi: body cap while reading', () => {
  /** A body of `chunks` chunks of 1 KiB that records how much was pulled and whether it was cancelled. */
  function endlessBody(chunks: number) {
    const probe = { pulled: 0, cancelled: false };
    const stream = new ReadableStream<Uint8Array>({
      pull(controller) {
        probe.pulled += 1;
        controller.enqueue(new Uint8Array(1024).fill(120));
        if (probe.pulled >= chunks) {
          controller.close();
        }
      },
      cancel() {
        probe.cancelled = true;
      },
    });
    return { probe, stream };
  }

  it('stops reading and cancels the stream once the cap is crossed', async () => {
    const { probe, stream } = endlessBody(100_000);
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response(stream, { status: 500 })).fetch,
    });

    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 500 },
    });
    // 64 KiB cap: a few more chunks than the cap may be in flight, never the whole megabytes.
    expect(probe.pulled).toBeLessThan(80);
    expect(probe.cancelled).toBe(true);
  });

  it('rejects early on a declared Content-Length above the cap without reading the body', async () => {
    const { probe, stream } = endlessBody(10);
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(
        () => new Response(stream, { status: 500, headers: { 'Content-Length': '5000000' } }),
      ).fetch,
    });

    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 500 },
    });
    expect(probe.pulled).toBeLessThanOrEqual(1);
    expect(probe.cancelled).toBe(true);
  });

  it('treats an oversized success body as an invalid response', async () => {
    const { stream } = endlessBody(100_000);
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response(stream, { status: 201 })).fetch,
    });
    expect(await api.exchange(validRequest)).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('still reads a body that is exactly at the cap', async () => {
    const padding = 'x'.repeat(64 * 1024 - 100);
    const body = JSON.stringify({ type: 'https://tpi.utn.frc/errors/rate-limited', p: padding });
    expect(new TextEncoder().encode(body).length).toBeLessThanOrEqual(64 * 1024);
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response(body, { status: 429 })).fetch,
    });
    expect(await api.exchange(validRequest)).toMatchObject({
      ok: false,
      error: { slug: 'rate-limited' },
    });
  });
});

describe('createHttpSessionApi: refresh and logout', () => {
  const credentials = { sessionId: 'abc', token: 'secret-token' };

  it('refresh is public and carries only the signed request body, never the session token', async () => {
    const f = fakeFetch(() => json(fixtures.refreshResponse.valid));
    const api = createHttpSessionApi({ baseUrl: 'http://gw', fetch: f.fetch });
    const request = fixtures.refreshRequest.valid as Parameters<typeof api.refresh>[1];

    const result = await api.refresh(credentials, request);

    expect(result.ok).toBe(true);
    const [call] = f.calls;
    expect(call?.url).toBe(
      'http://gw/api/practical-challenge/public/assessment/sessions/abc/token/refresh',
    );
    expect((call?.init.headers as Record<string, string>).Authorization).toBeUndefined();
    expect(call?.url).not.toContain('secret-token');
    expect(bodyOf(call?.init)).not.toContain('secret-token');
  });

  it('classifies a revoked session by type', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('session-revoked', 401), 401)).fetch,
    });
    const request = fixtures.refreshRequest.valid as Parameters<typeof api.refresh>[1];
    expect(await api.refresh(credentials, request)).toMatchObject({
      ok: false,
      error: { slug: 'session-revoked' },
    });
  });

  it('reads why a session was revoked, only on session-revoked', async () => {
    const request = fixtures.refreshRequest.valid as Parameters<
      ReturnType<typeof createHttpSessionApi>['refresh']
    >[1];
    const revoked = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json({ ...problemBody('session-revoked', 401), revocation_reason: 'SUPERSEDED' }, 401),
      ).fetch,
    });
    expect(await revoked.refresh(credentials, request)).toMatchObject({
      ok: false,
      error: { slug: 'session-revoked', revocationReason: 'SUPERSEDED' },
    });

    const other = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json({ ...problemBody('session-expired', 401), revocation_reason: 'SUPERSEDED' }, 401),
      ).fetch,
    });
    const result = await other.refresh(credentials, request);
    expect(result.ok ? undefined : result.error).not.toHaveProperty('revocationReason');
  });

  it('treats any 2xx of logout as notified, with or without a body', async () => {
    const f = fakeFetch(() => new Response(null, { status: 204 }));
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: f.fetch,
    });
    const request = fixtures.refreshRequest.valid as Parameters<typeof api.logout>[1];
    expect(await api.logout(credentials.sessionId, request)).toEqual({ ok: true, value: null });
    expect(JSON.parse(bodyOf(f.calls[0]?.init))).toEqual({
      signed_at: request.signedAt,
      signature: request.signature,
    });
    expect((f.calls[0]?.init.headers as Record<string, string>).Authorization).toBeUndefined();
  });

  it('reports a missing logout route as a problem value', async () => {
    const api = createHttpSessionApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => new Response('Not Found', { status: 404 })).fetch,
    });
    const request = fixtures.refreshRequest.valid as Parameters<typeof api.logout>[1];
    expect(await api.logout(credentials.sessionId, request)).toMatchObject({
      ok: false,
      error: { status: 404 },
    });
  });

  it('encodes the session id so it cannot add path segments', async () => {
    const f = fakeFetch(() => new Response(null, { status: 204 }));
    const request = fixtures.refreshRequest.valid as Parameters<
      ReturnType<typeof createHttpSessionApi>['logout']
    >[1];
    await createHttpSessionApi({ baseUrl: 'http://gw', fetch: f.fetch }).logout('../../x', request);
    expect(f.calls[0]?.url).toContain('..%2F..%2Fx');
  });
});

describe('parseRetryAfter', () => {
  it('reads seconds', () => {
    expect(parseRetryAfter('30', 0)).toBe(30);
  });

  it('reads an HTTP date relative to now', () => {
    const now = Date.UTC(2026, 9, 3, 12, 0, 0);
    expect(parseRetryAfter('Fri, 03 Oct 2026 12:00:45 GMT', now)).toBe(45);
    expect(parseRetryAfter('Fri, 03 Oct 2026 11:00:00 GMT', now)).toBe(0);
  });

  it.each([null, '', 'soon', '-5'])('ignores %j', (value) => {
    expect(parseRetryAfter(value, 0)).toBeUndefined();
  });
});

describe('createHttpSessionLifecycle (revision 1)', () => {
  const CREDENTIALS = { sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d', token: 'a.b.c' };

  it('sends the heartbeat as an authenticated POST with no body', async () => {
    const f = fakeFetch(() => new Response(null, { status: 204 }));
    const api = createHttpSessionLifecycle({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      newRequestId: () => 'rid-1',
    });
    expect(await api.heartbeat(CREDENTIALS)).toEqual({ ok: true, value: null });

    const [call] = f.calls;
    expect(call?.url).toBe(
      'http://gw/api/practical-challenge/assessment/sessions/5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d/heartbeat',
    );
    expect(call?.init.method).toBe('POST');
    const headers = call?.init.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer a.b.c');
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-1');
    expect(call?.init.body).toBeUndefined();
  });

  it('sends the readiness signal as an authenticated POST with no body', async () => {
    const f = fakeFetch(() => new Response(null, { status: 204 }));
    const api = createHttpSessionLifecycle({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      newRequestId: () => 'rid-2',
    });
    expect(await api.ready(CREDENTIALS)).toEqual({ ok: true, value: null });

    const [call] = f.calls;
    expect(call?.url).toBe(
      'http://gw/api/practical-challenge/assessment/sessions/5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d/ready',
    );
    expect(call?.init.method).toBe('POST');
    const headers = call?.init.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer a.b.c');
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-2');
    expect(call?.init.body).toBeUndefined();
  });

  it('reads and maps the lifecycle status with a GET', async () => {
    const body = {
      session_id: CREDENTIALS.sessionId,
      attempt_id: 'att-1',
      session_state: 'ACTIVE',
      connection: 'ONLINE',
      last_signal_at: '2026-11-02T13:00:00Z',
      heartbeat_interval_sec: 20,
      token_expires_at: '2026-11-02T13:10:00Z',
      workspace_status: 'READY',
      workspace_ready_at: '2026-11-02T12:59:00Z',
      activation_supported: true,
      activation_required: true,
      activation_state: 'ACTIVE',
      activated_at: '2026-11-02T13:01:00Z',
      activation_deadline: '2026-11-02T13:31:00Z',
      deadline: '2026-11-02T13:31:00Z',
      preparation_deadline_at: '2026-11-02T12:58:00Z',
      technical_deadline_at: '2026-11-02T13:31:00Z',
      absolute_deadline_at: null,
      technical_aborted_at: null,
      technical_abort_reason: null,
      cleanup_state: 'NOT_REQUIRED',
      cleanup_reason: null,
      closed_at: null,
      close_reason: null,
      accepting_pending_activity_until: null,
    };
    const f = fakeFetch(() => json(body));
    const api = createHttpSessionLifecycle({ baseUrl: 'http://gw', fetch: f.fetch });
    const result = await api.status(CREDENTIALS);
    expect(result.ok && result.value).toMatchObject({
      sessionId: CREDENTIALS.sessionId,
      activationState: 'ACTIVE',
      workspaceStatus: 'READY',
      deadline: '2026-11-02T13:31:00Z',
    });
    const [call] = f.calls;
    expect(call?.url).toBe(
      'http://gw/api/practical-challenge/assessment/sessions/5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d/status',
    );
    expect(call?.init.method).toBe('GET');
    expect(call?.init.body).toBeUndefined();
  });

  it('keeps the technical abort reason of a revoked session', async () => {
    const api = createHttpSessionLifecycle({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() =>
        json(
          {
            ...problemBody('session-revoked', 401),
            revocation_reason: 'TECHNICAL_ABORT',
          },
          401,
        ),
      ).fetch,
    });
    expect(await api.heartbeat(CREDENTIALS)).toEqual({
      ok: false,
      error: {
        kind: 'problem',
        status: 401,
        slug: 'session-revoked',
        revocationReason: 'TECHNICAL_ABORT',
      },
    });
  });
});
