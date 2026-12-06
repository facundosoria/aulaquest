import { describe, expect, it } from 'vitest';
import { PING_PATH, createBackendConnectivity } from './backend-connectivity';

const respond =
  (status: number): typeof fetch =>
  () =>
    Promise.resolve(new Response('', { status }));

describe('createBackendConnectivity', () => {
  it('is reachable on a 2xx from the public ping', async () => {
    const urls: string[] = [];
    const port = createBackendConnectivity({
      apiGatewayUrl: 'http://gw.test',
      fetch: (input) => {
        urls.push(typeof input === 'string' ? input : 'unexpected');
        return Promise.resolve(new Response('', { status: 200 }));
      },
    });
    expect(await port.check()).toEqual({ reachable: true });
    expect(urls).toEqual([`http://gw.test${PING_PATH}`]);
  });

  it('fails with the HTTP status on a non-2xx answer', async () => {
    const port = createBackendConnectivity({
      apiGatewayUrl: 'http://gw.test',
      fetch: respond(502),
    });
    const result = await port.check();
    expect(result.reachable).toBe(false);
    expect(result.detail).toContain('HTTP 502');
  });

  it('fails instead of throwing when the network is down', async () => {
    const port = createBackendConnectivity({
      apiGatewayUrl: 'http://gw.test',
      fetch: () => Promise.reject(new TypeError('fetch failed')),
    });
    expect(await port.check()).toEqual({
      reachable: false,
      detail: 'No se puede llegar a http://gw.test',
    });
  });

  it('reports a timeout distinctly', async () => {
    const port = createBackendConnectivity({
      apiGatewayUrl: 'http://gw.test',
      timeoutMs: 20,
      fetch: (_input, init) =>
        new Promise((_resolve, reject) => {
          init?.signal?.addEventListener('abort', () => {
            reject(new DOMException('aborted', 'TimeoutError'));
          });
        }),
    });
    const result = await port.check();
    expect(result.reachable).toBe(false);
    expect(result.detail).toContain('Sin respuesta');
  });
});
