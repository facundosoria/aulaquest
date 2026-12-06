import { afterEach, describe, expect, it, vi } from 'vitest';
import { httpRequest } from './api-http';
import { MAX_RESPONSE_BODY_BYTES, REQUEST_TIMEOUT_MS } from './api-request-policy';

const fetcher = vi.fn<typeof fetch>();
vi.stubGlobal('fetch', fetcher);
afterEach(() => {
  fetcher.mockReset();
  vi.restoreAllMocks();
});

const signal = () => new AbortController().signal;
const init = (over: Partial<Parameters<typeof httpRequest>[1]> = {}) => ({
  method: 'GET',
  headers: [],
  body: null,
  signal: signal(),
  ...over,
});

describe('httpRequest', () => {
  it('returns status, headers and the body of a normal response', async () => {
    fetcher.mockResolvedValueOnce(
      new Response('{"ok":true}', {
        status: 200,
        statusText: 'OK',
        headers: { 'content-type': 'application/json' },
      }),
    );
    const result = await httpRequest('http://127.0.0.1:4500/x', init());
    expect(result).toMatchObject({
      status: 200,
      statusText: 'OK',
      body: '{"ok":true}',
      truncated: false,
    });
    expect(result.headers).toContainEqual({ name: 'content-type', value: 'application/json' });
    const calledWith = fetcher.mock.calls[0]?.[1];
    expect(calledWith).toMatchObject({ method: 'GET', redirect: 'manual' });
    expect(calledWith?.body).toBeUndefined();
  });

  it('forwards the method, headers and body and never follows redirects', async () => {
    fetcher.mockResolvedValueOnce(new Response('created', { status: 201 }));
    const result = await httpRequest(
      'http://127.0.0.1:4500/x',
      init({
        method: 'POST',
        headers: [{ name: 'Content-Type', value: 'application/json' }],
        body: '{"a":1}',
      }),
    );
    expect(result.status).toBe(201);
    expect(result.body).toBe('created');
    expect(fetcher.mock.calls[0]?.[1]).toMatchObject({
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{"a":1}',
      redirect: 'manual',
    });
  });

  it('reads at most 2 MiB, truncates and warns on a larger body', async () => {
    fetcher.mockResolvedValueOnce(new Response('x'.repeat(MAX_RESPONSE_BODY_BYTES + 512)));
    const result = await httpRequest('http://127.0.0.1:4500/big', init());
    expect(result.truncated).toBe(true);
    expect(result.body.length).toBe(MAX_RESPONSE_BODY_BYTES);
  });

  it('handles an empty body and a null stream', async () => {
    fetcher.mockResolvedValueOnce(new Response(null, { status: 204 }));
    const result = await httpRequest('http://127.0.0.1:4500/empty', init());
    expect(result.status).toBe(204);
    expect(result.body).toBe('');
    expect(result.truncated).toBe(false);
  });

  it('propagates a transport failure to the caller (the controller turns it into data)', async () => {
    fetcher.mockRejectedValueOnce(new Error('connection refused'));
    await expect(httpRequest('http://127.0.0.1:4500/x', init())).rejects.toThrow(
      'connection refused',
    );
  });
});

describe('httpRequest: the request timeout', () => {
  /** Un backend que acepta la conexión y nunca contesta: el fetch sólo termina si lo abortan. */
  const neverAnswers = () =>
    fetcher.mockImplementationOnce(
      (_url, options) =>
        new Promise<Response>((_resolve, reject) => {
          options?.signal?.addEventListener('abort', () => {
            reject(new Error('aborted'));
          });
        }),
    );

  it('applies the policy timeout even when the caller passes its own signal', async () => {
    const timeout = new AbortController();
    const spy = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(timeout.signal);
    neverAnswers();
    // La señal del caller nunca se dispara: sólo el plazo puede cortar el request.
    const pending = httpRequest('http://127.0.0.1:4500/slow', init());
    timeout.abort();
    await expect(pending).rejects.toThrow('aborted');
    expect(spy).toHaveBeenCalledWith(REQUEST_TIMEOUT_MS);
  });

  it('applies the policy timeout when there is no signal at all', async () => {
    const timeout = new AbortController();
    vi.spyOn(AbortSignal, 'timeout').mockReturnValue(timeout.signal);
    neverAnswers();
    const pending = httpRequest('http://127.0.0.1:4500/slow', {
      method: 'GET',
      headers: [],
      body: null,
    });
    timeout.abort();
    await expect(pending).rejects.toThrow('aborted');
  });

  it('still stops when the caller cancels before the timeout', async () => {
    vi.spyOn(AbortSignal, 'timeout').mockReturnValue(new AbortController().signal);
    neverAnswers();
    const caller = new AbortController();
    const pending = httpRequest('http://127.0.0.1:4500/slow', init({ signal: caller.signal }));
    caller.abort();
    await expect(pending).rejects.toThrow('aborted');
  });

  it('gives fetch a signal that is not already aborted', async () => {
    fetcher.mockResolvedValueOnce(new Response('ok'));
    await httpRequest('http://127.0.0.1:4500/x', init());
    expect(fetcher.mock.calls[0]?.[1]?.signal?.aborted).toBe(false);
  });
});
