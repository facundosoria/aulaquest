/**
 * The gateway failure modes of the mock: what the API gateway (or nginx) answers by itself, before
 * the request reaches the backend. Raw HTTP, no client code.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { GATEWAY_MODES } from '../src/server';
import {
  BASE,
  SESSIONS,
  http,
  mockState,
  newRawDevice,
  pairRaw,
  slugOf,
  startMock,
  stopAllMocks,
} from './support';

afterEach(stopAllMocks);

const setMode = (mock: Awaited<ReturnType<typeof startMock>>, body: unknown) =>
  http(mock, 'POST', '/__mock/mode', { body });

describe('gateway modes: what each one answers', () => {
  it.each([
    ['gateway-429', 429, 'application/problem+json', 'too-many-attempts', '7'],
    ['gateway-503', 503, 'application/problem+json', 'service-unavailable', '7'],
    ['gateway-404', 404, 'application/problem+json', 'route-not-found', null],
  ] as const)('%s: HTTP %i with its own problem type', async (mode, status, type, slug, retry) => {
    const mock = await startMock();
    await setMode(mock, { mode, retryAfterSec: 7 });

    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody('ABCD-EFGH'),
    });

    expect(response.status).toBe(status);
    expect(response.headers.get('content-type')).toBe(type);
    expect(slugOf(response)).toBe(slug);
    expect(response.headers.get('retry-after')).toBe(retry);
    expect(response.json?.['status']).toBe(status);
  });

  it.each([
    ['nginx-413', 413, /413 Request Entity Too Large/],
    ['gateway-502-html', 502, /502 Bad Gateway/],
  ] as const)(
    '%s: HTTP %i with an HTML body that is not problem+json',
    async (mode, status, body) => {
      const mock = await startMock();
      await setMode(mock, { mode });

      const response = await http(mock, 'POST', SESSIONS, {
        body: newRawDevice().exchangeBody('ABCD-EFGH'),
      });

      expect(response.status).toBe(status);
      expect(response.headers.get('content-type')).toBe('text/html');
      expect(response.text).toMatch(body);
      expect(response.json).toBeUndefined();
    },
  );

  it('gateway-timeout holds the request longer than the client waits', async () => {
    const mock = await startMock();
    await setMode(mock, { mode: 'gateway-timeout', holdMs: 3_000 });

    await expect(
      fetch(`${mock.baseUrl()}${SESSIONS}`, {
        method: 'POST',
        body: '{}',
        signal: AbortSignal.timeout(150),
      }),
    ).rejects.toMatchObject({ name: 'TimeoutError' });
  });

  it('gateway-timeout ends as the gateway timeout (503 service-unavailable) if the client waits', async () => {
    const mock = await startMock();
    await setMode(mock, { mode: 'gateway-timeout', holdMs: 50, retryAfterSec: 3 });
    const response = await http(mock, 'POST', SESSIONS, { body: {} });
    expect(response.status).toBe(503);
    expect(slugOf(response)).toBe('service-unavailable');
    expect(response.headers.get('retry-after')).toBe('3');
  });

  it('knows exactly the documented modes', () => {
    expect([...GATEWAY_MODES]).toEqual([
      'gateway-429',
      'gateway-503',
      'gateway-404',
      'gateway-timeout',
      'nginx-413',
      'gateway-502-html',
    ]);
  });
});

describe('gateway modes: where they apply', () => {
  it('apply to the public assessment routes, renewal included', async () => {
    const mock = await startMock();
    const session = await pairRaw(mock);
    await setMode(mock, { mode: 'gateway-503' });

    const refresh = await http(mock, 'POST', `${SESSIONS}/${session.sessionId}/token/refresh`, {
      body: { signedAt: new Date().toISOString(), signature: 'x' },
    });
    expect(refresh.status).toBe(503);
    expect(slugOf(refresh)).toBe('service-unavailable');
    expect(refresh.headers.get('retry-after')).toBe('5');
  });

  it('leave the control endpoints, the web side and the public ping alone', async () => {
    const mock = await startMock();
    await setMode(mock, { mode: 'gateway-503' });

    expect((await http(mock, 'GET', '/__mock/state')).status).toBe(200);
    expect((await http(mock, 'POST', '/__mock/pairing-code')).status).toBe(201);
    expect(
      (await http(mock, 'POST', `${BASE}/assessment/attempts/1001/pairing-codes`)).status,
    ).toBe(201);
    expect((await http(mock, 'GET', `${BASE}/public/ping`)).status).toBe(200);
  });

  it('answer before the backend: a refused exchange does not spend the pairing code', async () => {
    const mock = await startMock();
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();
    await setMode(mock, { mode: 'gateway-503', times: 1 });

    const refused = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    expect(refused.status).toBe(503);
    expect((await mockState(mock)).sessions).toEqual([]);

    const ok = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
    expect(ok.status).toBe(201);
  });
});

describe('gateway modes: duration and control', () => {
  it('with times, switches back to normal by itself after N requests', async () => {
    const mock = await startMock();
    await setMode(mock, { mode: 'gateway-503', times: 2 });
    const device = newRawDevice();
    const { code } = mock.issuePairingCode();

    const statuses: number[] = [];
    for (let i = 0; i < 3; i++) {
      statuses.push(
        (await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) })).status,
      );
    }

    expect(statuses).toEqual([503, 503, 201]);
    expect((await mockState(mock)).mode).toBe('normal');
  });

  it('without times, stays on until set back to normal', async () => {
    const mock = await startMock();
    expect((await setMode(mock, { mode: 'gateway-429' })).json).toEqual({ mode: 'gateway-429' });
    for (let i = 0; i < 3; i++) {
      expect((await http(mock, 'POST', SESSIONS, { body: {} })).status).toBe(429);
    }
    expect((await mockState(mock)).mode).toBe('gateway-429');

    await setMode(mock, { mode: 'normal' });
    expect((await http(mock, 'POST', SESSIONS, { body: {} })).status).not.toBe(429);
  });

  it('is cleared by /__mock/reset', async () => {
    const mock = await startMock();
    await setMode(mock, { mode: 'gateway-404' });
    await http(mock, 'POST', '/__mock/reset');
    expect((await mockState(mock)).mode).toBe('normal');
  });

  it('still rejects an unknown mode', async () => {
    const mock = await startMock();
    expect((await setMode(mock, { mode: 'gateway-418' })).status).toBe(400);
  });
});
