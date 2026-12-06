import { createServer, type IncomingMessage, type ServerResponse } from 'node:http';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createCancellationToken, type DeviceProofBridge } from '@tpi/core';
import { startGitProofHttpProxy, type GitBackendResponse } from './git-proof-http-proxy';

/**
 * What the relay tells its observer about the backend's answer (a repository still being created is a
 * 503 `workspace-provisioning`), and that git still receives the very same answer.
 */

const sessionId = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const secret = 'a'.repeat(43);
const INFO_REFS = `/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`;
const TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

const proof: DeviceProofBridge = {
  signerReady: () => Promise.resolve(true),
  proofHeaders: () =>
    Promise.resolve({
      ok: true,
      headers: {
        'X-Assessment-Challenge-Id': 'challenge-1',
        'X-Assessment-Install-Id': 'install-1',
        'X-Assessment-Device-Proof': 'signature-1',
      },
    }),
};

const cleanups: (() => Promise<void>)[] = [];
afterEach(async () => {
  await Promise.all(cleanups.splice(0).map((cleanup) => cleanup()));
});

type Answer = (req: IncomingMessage, res: ServerResponse) => void;

async function rig(
  answer: Answer,
  onBackendResponse?: (response: GitBackendResponse) => void,
): Promise<{
  readonly get: (signal?: AbortSignal) => Promise<Response>;
  readonly seen: GitBackendResponse[];
}> {
  const upstream = createServer(answer);
  await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const seen: GitBackendResponse[] = [];
  const relay = await startGitProofHttpProxy({
    origin: `http://127.0.0.1:${String((upstream.address() as { port: number }).port)}`,
    sessionId,
    bridgeSecret: secret,
    credentials: { token: () => Promise.resolve('bearer-secret') },
    listenPort: 0,
    proof,
    signal: createCancellationToken(),
    onBackendResponse:
      onBackendResponse ??
      ((response) => {
        seen.push(response);
      }),
  });
  cleanups.push(async () => {
    await relay.close();
    await new Promise<void>((resolve) =>
      upstream.close(() => {
        resolve();
      }),
    );
  });
  return {
    seen,
    get: (signal) =>
      fetch(`http://127.0.0.1:${String(relay.port)}${INFO_REFS}`, {
        headers: { 'X-TPI-Git-Relay': secret },
        ...(signal === undefined ? {} : { signal }),
      }),
  };
}

const problem = (
  res: ServerResponse,
  status: number,
  slug: string,
  headers: Record<string, string> = {},
): void => {
  const body = JSON.stringify({ status, type: `${TYPE_PREFIX}${slug}`, detail: 'for the test' });
  res.writeHead(status, { 'Content-Type': 'application/problem+json', ...headers });
  res.end(body);
};

describe('Git proof HTTP relay: what it reports of the backend answer', () => {
  it('reports a 503 workspace-provisioning with its Retry-After, and git still gets it unchanged', async () => {
    const { get, seen } = await rig((_req, res) => {
      problem(res, 503, 'workspace-provisioning', { 'Retry-After': '3' });
    });

    const response = await get();

    expect(seen).toEqual([
      {
        status: 503,
        retryAfterSec: 3,
        problemType: `${TYPE_PREFIX}workspace-provisioning`,
      },
    ]);
    expect(response.status).toBe(503);
    expect(response.headers.get('retry-after')).toBe('3');
    expect(response.headers.get('content-type')).toBe('application/problem+json');
    expect(await response.json()).toMatchObject({
      type: `${TYPE_PREFIX}workspace-provisioning`,
    });
  });

  it('reports a 409 workspace-failed', async () => {
    const { get, seen } = await rig((_req, res) => {
      problem(res, 409, 'workspace-failed');
    });

    const response = await get();

    expect(seen).toEqual([{ status: 409, problemType: `${TYPE_PREFIX}workspace-failed` }]);
    expect(response.status).toBe(409);
  });

  it('reports the problem type of any other 503 or 409 problem as it is: the classifier decides', async () => {
    const { get, seen } = await rig((_req, res) => {
      problem(res, 503, 'service-unavailable', { 'Retry-After': '5' });
    });

    await get();

    expect(seen).toEqual([
      { status: 503, retryAfterSec: 5, problemType: `${TYPE_PREFIX}service-unavailable` },
    ]);
  });

  it.each([
    ['a missing Retry-After', undefined],
    ['an HTTP-date Retry-After', 'Wed, 21 Oct 2026 07:28:00 GMT'],
    ['a negative Retry-After', '-3'],
    ['a text Retry-After', 'soon'],
  ])('leaves retryAfterSec out for %s', async (_name, retryAfter) => {
    const { get, seen } = await rig((_req, res) => {
      problem(
        res,
        503,
        'workspace-provisioning',
        retryAfter === undefined ? {} : { 'Retry-After': retryAfter },
      );
    });

    await get();

    expect(seen).toEqual([{ status: 503, problemType: `${TYPE_PREFIX}workspace-provisioning` }]);
  });

  it('does not read the type of a 503 that is not problem+json (a proxy error page)', async () => {
    const { get, seen } = await rig((_req, res) => {
      res.writeHead(503, { 'Content-Type': 'text/html' });
      res.end('<html>503 Service Unavailable</html>');
    });

    const response = await get();

    expect(seen).toEqual([{ status: 503 }]);
    expect(await response.text()).toBe('<html>503 Service Unavailable</html>');
  });

  it('does not read the type of a problem+json body that is not JSON', async () => {
    const { get, seen } = await rig((_req, res) => {
      res.writeHead(503, { 'Content-Type': 'application/problem+json' });
      res.end('not json');
    });

    const response = await get();

    expect(seen).toEqual([{ status: 503 }]);
    expect(await response.text()).toBe('not json');
  });

  it('does not buffer or read an answer that is neither 503 nor 409', async () => {
    const { get, seen } = await rig((_req, res) => {
      problem(res, 404, 'workspace-provisioning');
    });

    expect((await get()).status).toBe(404);
    expect(seen).toEqual([{ status: 404 }]);
  });

  it('reports a successful answer too, so a later success supersedes an earlier refusal', async () => {
    const { get, seen } = await rig((_req, res) => {
      res.writeHead(200, { 'Content-Type': 'application/x-git-upload-pack-advertisement' });
      res.end('0000');
    });

    const response = await get();

    expect(seen).toEqual([{ status: 200 }]);
    expect(await response.text()).toBe('0000');
  });

  it('forwards the answer even when the observer throws', async () => {
    const { get } = await rig(
      (_req, res) => {
        problem(res, 503, 'workspace-provisioning', { 'Retry-After': '3' });
      },
      () => {
        throw new Error('observer bug');
      },
    );

    expect((await get()).status).toBe(503);
  });

  it('survives git hanging up while the problem body is still being buffered', async () => {
    let finishBody: () => void = () => undefined;
    const bodyHeld = new Promise<void>((resolve) => {
      finishBody = resolve;
    });
    let reachedUpstream: () => void = () => undefined;
    const upstreamReached = new Promise<void>((resolve) => {
      reachedUpstream = resolve;
    });
    let calls = 0;
    const { get, seen } = await rig((_req, res) => {
      calls += 1;
      if (calls > 1) {
        problem(res, 503, 'workspace-provisioning', { 'Retry-After': '3' });
        return;
      }
      res.writeHead(503, { 'Content-Type': 'application/problem+json' });
      res.write('{"type":"');
      reachedUpstream();
      void bodyHeld.then(() => {
        res.end(`${TYPE_PREFIX}workspace-provisioning"}`);
      });
    });
    const aborter = new AbortController();
    const hungUp = get(aborter.signal).catch(() => undefined);
    await upstreamReached;
    aborter.abort();
    await hungUp;
    finishBody();
    await vi.waitFor(() => {
      expect(seen).toHaveLength(1);
    });

    // The relay did not throw on the destroyed response: the next request is served normally.
    const next = await get();
    expect(next.status).toBe(503);
    expect(next.headers.get('retry-after')).toBe('3');
  });
});
