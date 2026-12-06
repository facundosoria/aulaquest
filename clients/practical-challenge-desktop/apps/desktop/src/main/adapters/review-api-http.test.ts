import { ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import { describe, expect, it, vi } from 'vitest';
import { createHttpReviewExchange, resolveAnnouncedArchiveUrl } from './review-api-http';

const DIGEST = `sha256:${'a'.repeat(64)}`;

function exchangeBody(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    review_token: 'review-token-value',
    expires_at: '2026-11-15T18:00:00Z',
    review_package: {
      attempt_id: 'a-1001',
      submitted_sha: 'abcdef0123456789abcdef0123456789abcdef01',
      stack: {
        schema_version: 2,
        toolchains: [
          {
            alias: 'api',
            image: `maven@${DIGEST}`,
            workdir: '/workspace/components/api',
            kinds: ['RUN'],
            limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
            runner_profile: 'maven',
            component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
            command: ['mvn', '-q', '-B', 'spring-boot:run'],
          },
        ],
        ports: [
          {
            name: 'api',
            container_port: 8080,
            host_port: 18080,
            protocol: 'tcp',
            toolchain: 'api',
          },
        ],
        network: { egress: 'NONE', hosts: [] },
      },
      archive: { url: 'https://gateway.example/a.zip', sha256: 'b'.repeat(64), bytes: 2048 },
    },
    ...overrides,
  };
}

function jsonResponse(body: unknown, init: ResponseInit = {}): Response {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
    ...init,
  });
}

const baseUrl = 'https://gateway.example';

describe('http review exchange', () => {
  it('posts to the public review exchange with the contract headers and parses the package', async () => {
    const fetchMock = vi.fn<typeof fetch>(() => Promise.resolve(jsonResponse(exchangeBody())));
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: fetchMock,
      newRequestId: () => 'request-1',
    });
    const result = await exchange('7KQ2-M9XP');
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value.token).toBe('review-token-value');
    expect(result.value.reviewPackage.attemptId).toBe('a-1001');

    const [url, init] = fetchMock.mock.calls[0] ?? [];
    // The contract the backend is being aligned to: the code is the path, with no body and no device
    // key. Nothing else travels besides the contract headers and the request id.
    expect(url).toBe(
      `${baseUrl}/api/practical-challenge/public/review/sessions/7KQ2-M9XP/exchange`,
    );
    expect(init?.method).toBe('POST');
    expect(init?.body).toBeUndefined();
    expect(init?.redirect).toBe('error');
    expect(init?.headers).toMatchObject({
      [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
      'X-Request-Id': 'request-1',
    });
    expect(Object.keys(init?.headers ?? {})).toEqual([
      'Accept',
      ASSESSMENT_CONTRACT_HEADER,
      'X-Request-Id',
    ]);
  });

  it('sends the signed ticket the code was issued with', async () => {
    const fetchMock = vi.fn<typeof fetch>(() => Promise.resolve(jsonResponse(exchangeBody())));
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: fetchMock,
      newRequestId: () => 'request-1',
    });

    await exchange('7KQ2-M9XP', 'ticket.payload');

    const init = fetchMock.mock.calls[0]?.[1];
    expect(init?.headers).toMatchObject({ 'X-Review-Ticket': 'ticket.payload' });
  });

  it('resolves the announced archive path against the gateway base', async () => {
    const announced = '/api/practical-challenge/public/review/sessions/a-1001/archive';
    const body = exchangeBody();
    const reviewPackage = body['review_package'] as Record<string, unknown>;
    reviewPackage['archive'] = { ...(reviewPackage['archive'] as object), url: announced };
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.resolve(jsonResponse(body)),
    });
    const result = await exchange('7KQ2-M9XP');
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value.reviewPackage.archive.url).toBe(`${baseUrl}${announced}`);
  });

  it('joins a base with a trailing slash without doubling it', async () => {
    const announced = '/api/practical-challenge/public/review/sessions/a-1001/archive';
    const body = exchangeBody();
    const reviewPackage = body['review_package'] as Record<string, unknown>;
    reviewPackage['archive'] = { ...(reviewPackage['archive'] as object), url: announced };
    const exchange = createHttpReviewExchange({
      baseUrl: `${baseUrl}/`,
      fetch: () => Promise.resolve(jsonResponse(body)),
    });
    const result = await exchange('7KQ2-M9XP');
    expect(result.ok && result.value.reviewPackage.archive.url).toBe(`${baseUrl}${announced}`);
  });

  it('leaves an absolute archive URL of the gateway untouched', async () => {
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.resolve(jsonResponse(exchangeBody())),
    });
    const result = await exchange('7KQ2-M9XP');
    expect(result.ok && result.value.reviewPackage.archive.url).toBe(
      'https://gateway.example/a.zip',
    );
  });

  it.each([
    '//evil.example/archive.zip',
    '/\\evil.example/archive.zip',
    'archive.zip',
    'https://backend.example/a.zip',
    'https://user:pass@backend.example/a.zip',
    'http://backend.example/a.zip',
    'ftp://backend.example/a.zip',
  ])('refuses the announced archive %s instead of pointing it at another host', async (url) => {
    const body = exchangeBody();
    const reviewPackage = body['review_package'] as Record<string, unknown>;
    reviewPackage['archive'] = { ...(reviewPackage['archive'] as object), url };
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.resolve(jsonResponse(body)),
    });
    expect(await exchange('7KQ2-M9XP')).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('does not mutate the body it resolves', () => {
    const body = exchangeBody();
    const reviewPackage = body['review_package'] as Record<string, unknown>;
    reviewPackage['archive'] = {
      ...(reviewPackage['archive'] as object),
      url: '/api/practical-challenge/public/review/x/archive',
    };
    const resolved = resolveAnnouncedArchiveUrl(body, baseUrl) as Record<string, unknown>;
    expect((reviewPackage['archive'] as { url: string }).url).toBe(
      '/api/practical-challenge/public/review/x/archive',
    );
    const resolvedPackage = resolved['review_package'] as Record<string, unknown>;
    expect((resolvedPackage['archive'] as { url: string }).url).toBe(
      `${baseUrl}/api/practical-challenge/public/review/x/archive`,
    );
    // Anything that is not the expected shape is passed through for the contract to refuse.
    expect(resolveAnnouncedArchiveUrl(null, baseUrl)).toBeNull();
    expect(resolveAnnouncedArchiveUrl({ review_package: 'x' }, baseUrl)).toEqual({
      review_package: 'x',
    });
    expect(
      resolveAnnouncedArchiveUrl({ review_package: { archive: { url: 7 } } }, baseUrl),
    ).toEqual({
      review_package: { archive: { url: 7 } },
    });
  });

  it('answers a refused exchange as data, with the retry hint when the server sends one', async () => {
    const fetchMock = vi.fn<typeof fetch>(() =>
      Promise.resolve(
        jsonResponse(
          { type: 'https://tpi.utn.frc/errors/rate-limited', status: 429, title: 'Too many' },
          { status: 429, headers: { 'Retry-After': '20' } },
        ),
      ),
    );
    const exchange = createHttpReviewExchange({ baseUrl, fetch: fetchMock });
    expect(await exchange('7KQ2-M9XP')).toEqual({
      ok: false,
      error: { kind: 'problem', status: 429, slug: 'rate-limited', retryAfterSec: 20 },
    });
  });

  it('reports an unreachable or timed-out server', async () => {
    const unreachable = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.reject(new Error('ECONNREFUSED')),
    });
    expect(await unreachable('7KQ2-M9XP')).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: false },
    });

    const timeout = Object.assign(new Error('timed out'), { name: 'TimeoutError' });
    const timedOut = createHttpReviewExchange({ baseUrl, fetch: () => Promise.reject(timeout) });
    expect(await timedOut('7KQ2-M9XP')).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: true },
    });
  });

  it('refuses a body that is not the contract, and a stack this app cannot run', async () => {
    const invalid = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.resolve(jsonResponse({ review_token: 'x' })),
    });
    expect(await invalid('7KQ2-M9XP')).toEqual({ ok: false, error: { kind: 'invalid-response' } });

    const badStack = createHttpReviewExchange({
      baseUrl,
      fetch: () =>
        Promise.resolve(jsonResponse(exchangeBody({ review_package: { attempt_id: 'a-1' } }))),
    });
    const result = await badStack('7KQ2-M9XP');
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.error.kind).toBe('invalid-response');
  });

  it('reports an unsupported stack of a well-formed body', async () => {
    const body = exchangeBody();
    const stack = body['review_package'] as Record<string, unknown>;
    stack['stack'] = { schemaVersion: 2, toolchains: [], ports: [] };
    const exchange = createHttpReviewExchange({
      baseUrl,
      fetch: () => Promise.resolve(jsonResponse(body)),
    });
    const result = await exchange('7KQ2-M9XP');
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.error.kind).toBe('unsupported-stack');
  });
});
