import { describe, expect, it, vi } from 'vitest';
import {
  DEADLINE_UPLOAD_TIMEOUT_MS,
  createHttpDeadlineUploadApi,
} from './deadline-upload-api-http';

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
  timestamp: '2026-11-02T13:31:05Z',
  status,
  error: 'x',
  message: 'm',
  type: `https://tpi.utn.frc/errors/${slug}`,
  detail: 'd',
});

const SHA = '3f2a9c1d5e7b8a0c4d6e1f2a3b4c5d6e7f8a9b0c';
const PROOF = {
  sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  commitSha: SHA,
  signedAt: '2026-11-02T13:31:05.000Z',
  signature: 'c2ln',
} as const;

const REQUEST = { token: 'tok-secret', attemptId: '1001', proof: PROOF } as const;
const CLAIM = { upload_id: 'up-1', upload_until: '2026-11-02T13:34:05Z' };

describe('createHttpDeadlineUploadApi', () => {
  it('posts the sealed commit and its proof in snake_case, and reads the window', async () => {
    const f = fakeFetch(() => json(CLAIM));
    const api = createHttpDeadlineUploadApi({
      baseUrl: 'http://gw',
      fetch: f.fetch,
      newRequestId: () => 'rid-1',
    });

    const result = await api.claimUpload(REQUEST);

    const [call] = f.calls;
    expect(call?.url).toBe(
      'http://gw/api/practical-challenge/assessment/attempts/1001/deadline-upload',
    );
    expect(call?.init.method).toBe('POST');
    expect(JSON.parse(call?.init.body as string)).toEqual({
      session_id: PROOF.sessionId,
      commit_sha: PROOF.commitSha,
      signed_at: PROOF.signedAt,
      signature: PROOF.signature,
    });
    const headers = call?.init.headers as Record<string, string>;
    expect(headers['X-Assessment-Contract']).toBe('1.1');
    expect(headers['X-Request-Id']).toBe('rid-1');
    expect(headers.Authorization).toBe('Bearer tok-secret');
    expect(headers['Content-Type']).toBe('application/json');
    expect(call?.init.redirect).toBe('error');
    expect(call?.init.signal).toBeInstanceOf(AbortSignal);
    expect(result).toEqual({
      ok: true,
      value: { uploadId: 'up-1', uploadUntil: '2026-11-02T13:34:05Z' },
    });
  });

  it('applies its own timeout to the call', async () => {
    const spy = vi.spyOn(AbortSignal, 'timeout');
    const f = fakeFetch(() => json(CLAIM));
    const api = createHttpDeadlineUploadApi({ baseUrl: 'http://gw', fetch: f.fetch });

    await api.claimUpload(REQUEST);

    expect(spy).toHaveBeenCalledWith(DEADLINE_UPLOAD_TIMEOUT_MS);
    spy.mockRestore();
  });

  it('returns a refusal as a value branching on the problem slug', async () => {
    const api = createHttpDeadlineUploadApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json(problemBody('deadline-upload-window-closed', 409), 409)).fetch,
    });

    expect(await api.claimUpload(REQUEST)).toEqual({
      ok: false,
      error: { kind: 'problem', status: 409, slug: 'deadline-upload-window-closed' },
    });
  });

  it('treats a claim of the wrong shape as an invalid response', async () => {
    const api = createHttpDeadlineUploadApi({
      baseUrl: 'http://gw',
      fetch: fakeFetch(() => json({ uploadId: 'up-1', uploadUntil: 'later' })).fetch,
    });

    expect(await api.claimUpload(REQUEST)).toEqual({
      ok: false,
      error: { kind: 'invalid-response' },
    });
  });

  it('keeps a timeout a value, never a rejection', async () => {
    const api = createHttpDeadlineUploadApi({
      baseUrl: 'http://gw',
      fetch: () => Promise.reject(new DOMException('The operation timed out', 'TimeoutError')),
    });

    expect(await api.claimUpload(REQUEST)).toEqual({
      ok: false,
      error: { kind: 'network', timedOut: true },
    });
  });

  it('encodes the attempt id so it cannot add path segments', async () => {
    const f = fakeFetch(() => json(CLAIM));
    await createHttpDeadlineUploadApi({ baseUrl: 'http://gw', fetch: f.fetch }).claimUpload({
      ...REQUEST,
      attemptId: '../../x',
    });
    expect(f.calls[0]?.url).toContain('..%2F..%2Fx');
  });

  it('never puts the token in the body or the URL', async () => {
    const f = fakeFetch(() => json(CLAIM));
    await createHttpDeadlineUploadApi({ baseUrl: 'http://gw', fetch: f.fetch }).claimUpload({
      ...REQUEST,
      token: 'secret-token',
    });
    const [call] = f.calls;
    expect(call?.url).not.toContain('secret-token');
    expect(call?.init.body as string).not.toContain('secret-token');
  });
});
