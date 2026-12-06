import {
  createServer,
  request as httpRequest,
  type IncomingMessage,
  type ServerResponse,
} from 'node:http';
import { connect } from 'node:net';
import { describe, expect, it } from 'vitest';
import { ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import { createCancellationToken, type CancellationToken, type DeviceProofBridge } from '@tpi/core';
import {
  newGitRelaySecret,
  startGitProofHttpProxy,
  type GitProofHttpProxy,
  type GitProofHttpProxyOptions,
} from './git-proof-http-proxy';

const sessionId = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const secret = 'a'.repeat(43);

function proofBridge() {
  let calls = 0;
  const proof: DeviceProofBridge = {
    signerReady: () => Promise.resolve(true),
    proofHeaders: () => {
      calls += 1;
      return Promise.resolve({
        ok: true,
        headers: {
          'X-Assessment-Challenge-Id': `challenge-${String(calls)}`,
          'X-Assessment-Install-Id': 'install-1',
          'X-Assessment-Device-Proof': `signature-${String(calls)}`,
        },
      });
    },
  };
  return { proof, calls: () => calls };
}

interface RawReply {
  readonly status: number;
  readonly body: string;
}

/** Sends raw bytes so duplicate or malformed headers reach the relay instead of Node's client. */
function rawHttp(port: number, request: string): Promise<RawReply> {
  return new Promise((resolve, reject) => {
    const socket = connect(port, '127.0.0.1');
    const chunks: Buffer[] = [];
    let settled = false;
    const finish = (): void => {
      if (settled) return;
      settled = true;
      const text = Buffer.concat(chunks).toString('utf8');
      const separator = text.indexOf('\r\n\r\n');
      const status = Number(/^HTTP\/1\.\d (\d{3})/.exec(text.slice(0, separator))?.[1] ?? 0);
      resolve({ status, body: separator < 0 ? '' : text.slice(separator + 4) });
    };
    socket.on('connect', () => socket.write(request));
    socket.on('data', (chunk: Buffer) => chunks.push(chunk));
    socket.on('end', finish);
    socket.on('close', finish);
    socket.on('error', reject);
  });
}

const infoRefsPath = `/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`;
const receivePackPath = `/api/practical-challenge/assessment/git/${sessionId}/repo.git/git-receive-pack`;

interface RelayRig {
  readonly relay: GitProofHttpProxy;
  readonly bridge: ReturnType<typeof proofBridge>;
  readonly upstreamCalls: () => number;
  readonly url: (path: string) => string;
  close(): Promise<void>;
}

async function relayRig(
  upstreamHandler: (req: IncomingMessage, res: ServerResponse) => void = (_req, res) =>
    res.end('never'),
  overrides: Partial<GitProofHttpProxyOptions> = {},
): Promise<RelayRig> {
  let upstreamCalls = 0;
  const upstream = createServer((req, res) => {
    upstreamCalls += 1;
    upstreamHandler(req, res);
  });
  await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
  const port = (upstream.address() as { port: number }).port;
  const bridge = proofBridge();
  const relay = await startGitProofHttpProxy({
    origin: `http://127.0.0.1:${String(port)}`,
    sessionId,
    bridgeSecret: secret,
    credentials: { token: () => Promise.resolve('bearer-secret') },
    listenPort: 0,
    proof: bridge.proof,
    signal: createCancellationToken(),
    ...overrides,
  });
  return {
    relay,
    bridge,
    upstreamCalls: () => upstreamCalls,
    url: (path) => `http://127.0.0.1:${String(relay.port)}${path}`,
    close: async () => {
      await relay.close();
      await new Promise<void>((resolve) => {
        upstream.close(() => {
          resolve();
        });
      });
    },
  };
}

describe('Git proof HTTP relay', () => {
  it.each(['proof', 'token'] as const)(
    'does not forward or expose secrets when the session is cancelled during pending %s acquisition',
    async (pendingStage) => {
      let resolvePending: (() => void) | undefined;
      let upstreamCalls = 0;
      const upstream = createServer((_req, res) => {
        upstreamCalls += 1;
        res.end('unexpected');
      });
      await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
      const port = (upstream.address() as { port: number }).port;
      const relayPortProbe = createServer();
      await new Promise<void>((resolve) => relayPortProbe.listen(0, '127.0.0.1', resolve));
      const relayPort = (relayPortProbe.address() as { port: number }).port;
      await new Promise<void>((resolve, reject) =>
        relayPortProbe.close((error) => {
          if (error) reject(error);
          else resolve();
        }),
      );
      const baseSignal = createCancellationToken();
      let sessionAborted = false;
      const signal: CancellationToken = {
        get aborted() {
          return sessionAborted;
        },
        onAbort(listener) {
          baseSignal.onAbort(listener);
        },
        abort() {
          sessionAborted = true;
          baseSignal.abort();
        },
      };
      const proof: DeviceProofBridge = {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () =>
          pendingStage === 'proof'
            ? new Promise((resolve) => {
                resolvePending = () => {
                  resolve({
                    ok: true,
                    headers: {
                      'X-Assessment-Challenge-Id': 'challenge-secret',
                      'X-Assessment-Install-Id': 'install-secret',
                      'X-Assessment-Device-Proof': 'proof-secret',
                    },
                  });
                };
              })
            : Promise.resolve({
                ok: true,
                headers: {
                  'X-Assessment-Challenge-Id': 'challenge-secret',
                  'X-Assessment-Install-Id': 'install-secret',
                  'X-Assessment-Device-Proof': 'proof-secret',
                },
              }),
      };
      const relay = await startGitProofHttpProxy({
        origin: `http://127.0.0.1:${String(port)}`,
        sessionId,
        bridgeSecret: secret,
        credentials: {
          token: () =>
            pendingStage === 'token'
              ? new Promise<string>((resolve) => {
                  resolvePending = () => {
                    resolve('bearer-secret');
                  };
                })
              : Promise.resolve('bearer-secret'),
        },
        listenPort: relayPort,
        proof,
        signal,
      });
      try {
        const responsePromise = fetch(
          `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
          { headers: { 'X-TPI-Git-Relay': secret } },
        ).then(
          (response) => response.text().then((text) => ({ status: response.status, text })),
          () => null,
        );
        while (resolvePending === undefined) await new Promise((resolve) => setTimeout(resolve, 0));
        sessionAborted = true;
        resolvePending();
        const response = await responsePromise;
        expect(upstreamCalls).toBe(0);
        expect(response).not.toBeNull();
        expect(response?.status).toBe(503);
        expect(response?.text).not.toContain('secret');
      } finally {
        await relay.close();
        await new Promise<void>((resolve) => {
          upstream.close(() => {
            resolve();
          });
        });
      }
    },
  );

  it('uses a fresh proof per Smart HTTP request and preserves the full inbound path and push trigger', async () => {
    let tokenCall = 0;
    const seen: Array<{
      path: string;
      challenge: string;
      authorization: string;
      contract: string;
      trigger?: string;
      body: string;
    }> = [];
    const upstream = createServer((req, res) => {
      let body = '';
      req.setEncoding('utf8');
      req.on('data', (chunk) => {
        body += String(chunk);
      });
      req.on('end', () => {
        seen.push({
          path: req.url ?? '',
          challenge: req.headers['x-assessment-challenge-id'] as string,
          authorization: req.headers.authorization as string,
          contract: req.headers['x-assessment-contract'] as string,
          ...(typeof req.headers['x-assessment-push-trigger'] === 'string'
            ? { trigger: req.headers['x-assessment-push-trigger'] }
            : {}),
          body,
        });
        res.writeHead(200, { 'Content-Type': 'application/x-git-receive-pack-result' });
        res.end('ACK\0');
      });
    });
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const port = (upstream.address() as { port: number }).port;
    const bridge = proofBridge();
    const signal = createCancellationToken();
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(port)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve(`bearer-${String(++tokenCall)}`) },
      listenPort: 0,
      proof: bridge.proof,
      signal,
    });
    try {
      const request = (
        path: string,
        method = 'GET',
        headers: Record<string, string> = {},
        body?: string,
      ) =>
        fetch(`http://127.0.0.1:${String(relay.port)}/api/practical-challenge/${path}`, {
          method,
          headers: { 'X-TPI-Git-Relay': secret, ...headers },
          ...(body === undefined ? {} : { body }),
        });
      const advertisement = await request(
        `assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
      );
      expect(await advertisement.text()).toBe('ACK\0');
      const push = await request(
        `assessment/git/${sessionId}/repo.git/git-receive-pack`,
        'POST',
        {
          'Content-Type': 'application/x-git-receive-pack-request',
          'X-TPI-Operation': 'STUDENT',
        },
        'push bytes',
      );
      expect(await push.text()).toBe('ACK\0');
      expect(bridge.calls()).toBe(2);
      expect(seen).toEqual([
        {
          path: `/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
          challenge: 'challenge-1',
          authorization: 'Bearer bearer-1',
          contract: ASSESSMENT_CONTRACT_VERSION,
          body: '',
        },
        {
          path: `/api/practical-challenge/assessment/git/${sessionId}/repo.git/git-receive-pack`,
          challenge: 'challenge-2',
          authorization: 'Bearer bearer-2',
          contract: ASSESSMENT_CONTRACT_VERSION,
          trigger: 'STUDENT',
          body: 'push bytes',
        },
      ]);
    } finally {
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  });

  it('rejects duplicate push-trigger headers without signing or forwarding', async () => {
    const rig = await relayRig();
    try {
      // `http.request` refuses duplicate header names before they leave the process, so the
      // request must be written raw for the relay's own ambiguity check to run.
      const response = await rawHttp(
        rig.relay.port,
        [
          `POST ${receivePackPath} HTTP/1.1`,
          `Host: 127.0.0.1:${String(rig.relay.port)}`,
          `X-TPI-Git-Relay: ${secret}`,
          'Content-Type: application/x-git-receive-pack-request',
          'X-Assessment-Push-Trigger: STUDENT',
          'x-assessment-push-trigger: AUTO_PERIODIC',
          'Content-Length: 1',
          'Connection: close',
          '',
          'x',
        ].join('\r\n'),
      );

      expect(response.status).toBe(400);
      expect(response.body).toBe('Ambiguous push trigger');
      expect(rig.bridge.calls()).toBe(0);
      expect(rig.upstreamCalls()).toBe(0);
    } finally {
      await rig.close();
    }
  });

  describe('the deadline upload claim', () => {
    const uploadId = '0f8fad5b-d9cb-469f-a165-70867728950e';
    const receiveAdvertisementPath = `/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-receive-pack`;
    const receivePackContentType = 'application/x-git-receive-pack-request';

    it('forwards it only on the receive advertisement and the final receive-pack', async () => {
      const seen: Record<string, string | string[] | undefined>[] = [];
      const rig = await relayRig((req, res) => {
        seen.push({ ...req.headers });
        res.end('ACK');
      });
      try {
        const advertisement = await fetch(rig.url(receiveAdvertisementPath), {
          headers: { 'X-TPI-Git-Relay': secret, 'X-TPI-Deadline-Upload': uploadId },
        });
        expect(await advertisement.text()).toBe('ACK');
        const push = await fetch(rig.url(receivePackPath), {
          method: 'POST',
          headers: {
            'X-TPI-Git-Relay': secret,
            'X-TPI-Deadline-Upload': uploadId,
            'X-TPI-Operation': 'DEADLINE',
            'Content-Type': receivePackContentType,
          },
          body: 'push bytes',
        });
        expect(await push.text()).toBe('ACK');

        expect(seen[0]).toMatchObject({ 'x-assessment-deadline-upload': uploadId });
        // The advertisement of a receive-pack is not a push: it carries no trigger.
        expect(seen[0]?.['x-assessment-push-trigger']).toBeUndefined();
        expect(seen[1]).toMatchObject({
          'x-assessment-deadline-upload': uploadId,
          'x-assessment-push-trigger': 'SUBMIT',
        });
        for (const headers of seen) {
          expect(headers['x-tpi-deadline-upload']).toBeUndefined();
          expect(headers['x-tpi-operation']).toBeUndefined();
        }
        expect(rig.bridge.calls()).toBe(2);
      } finally {
        await rig.close();
      }
    });

    it.each<[string, string, 'GET' | 'POST', Record<string, string>, string | undefined, string]>([
      [
        'the upload advertisement',
        infoRefsPath,
        'GET',
        { 'X-TPI-Deadline-Upload': uploadId },
        undefined,
        'Deadline upload is scoped to the final push',
      ],
      [
        'a receive-pack under another trigger',
        receivePackPath,
        'POST',
        {
          'X-TPI-Deadline-Upload': uploadId,
          'X-TPI-Operation': 'STUDENT',
          'Content-Type': receivePackContentType,
        },
        'push bytes',
        'Deadline upload requires the final push trigger',
      ],
      [
        'a final trigger without a claim',
        receivePackPath,
        'POST',
        { 'X-TPI-Operation': 'DEADLINE', 'Content-Type': receivePackContentType },
        'push bytes',
        'Deadline push without an upload claim',
      ],
    ])(
      'refuses %s before signing or forwarding',
      async (_name, path, method, headers, body, text) => {
        const rig = await relayRig();
        try {
          const response = await fetch(rig.url(path), {
            method,
            headers: { 'X-TPI-Git-Relay': secret, ...headers },
            ...(body === undefined ? {} : { body }),
          });
          expect(response.status).toBe(400);
          expect(await response.text()).toBe(text);
          expect(rig.bridge.calls()).toBe(0);
          expect(rig.upstreamCalls()).toBe(0);
        } finally {
          await rig.close();
        }
      },
    );

    it('refuses a raw client-provided backend header without signing or forwarding', async () => {
      const rig = await relayRig();
      try {
        const response = await fetch(rig.url(receivePackPath), {
          method: 'POST',
          headers: {
            'X-TPI-Git-Relay': secret,
            'X-Assessment-Deadline-Upload': uploadId,
            'Content-Type': receivePackContentType,
          },
          body: 'push bytes',
        });
        expect(response.status).toBe(400);
        expect(await response.text()).toBe('Deadline upload is assigned by the desktop relay');
        expect(rig.bridge.calls()).toBe(0);
        expect(rig.upstreamCalls()).toBe(0);
      } finally {
        await rig.close();
      }
    });

    it('refuses duplicate or malformed internal claims', async () => {
      const rig = await relayRig();
      try {
        const duplicate = await rawHttp(
          rig.relay.port,
          [
            `POST ${receivePackPath} HTTP/1.1`,
            `Host: 127.0.0.1:${String(rig.relay.port)}`,
            `X-TPI-Git-Relay: ${secret}`,
            `X-TPI-Deadline-Upload: ${uploadId}`,
            `x-tpi-deadline-upload: ${uploadId}`,
            `Content-Type: ${receivePackContentType}`,
            'Content-Length: 1',
            'Connection: close',
            '',
            'x',
          ].join('\r\n'),
        );
        expect(duplicate).toEqual({ status: 400, body: 'Ambiguous deadline upload' });

        const malformed = await rawHttp(
          rig.relay.port,
          [
            `POST ${receivePackPath} HTTP/1.1`,
            `Host: 127.0.0.1:${String(rig.relay.port)}`,
            `X-TPI-Git-Relay: ${secret}`,
            'X-TPI-Deadline-Upload: grant-1',
            `Content-Type: ${receivePackContentType}`,
            'Content-Length: 1',
            'Connection: close',
            '',
            'x',
          ].join('\r\n'),
        );
        expect(malformed).toEqual({ status: 400, body: 'Invalid deadline upload' });
        expect(rig.bridge.calls()).toBe(0);
        expect(rig.upstreamCalls()).toBe(0);
      } finally {
        await rig.close();
      }
    });
  });

  it('rejects request bodies above the relay bound before asking for device proof', async () => {
    const bridge = proofBridge();
    const upstream = createServer((_req, res) => res.end('never'));
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const port = (upstream.address() as { port: number }).port;
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(port)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: bridge.proof,
      signal: createCancellationToken(),
    });
    try {
      const response = await new Promise<number>((resolve, reject) => {
        const request = httpRequest(
          `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/git-receive-pack`,
          {
            method: 'POST',
            headers: {
              'X-TPI-Git-Relay': secret,
              'Content-Type': 'application/x-git-receive-pack-request',
              'Content-Length': String(512 * 1024 * 1024 + 1),
            },
          },
          (answer) => {
            answer.resume();
            resolve(answer.statusCode ?? 0);
          },
        );
        request.on('error', reject);
        request.flushHeaders();
      });
      expect(response).toBe(413);
      expect(bridge.calls()).toBe(0);
    } finally {
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  });

  it('rejects missing relay authentication, Basic auth, and non-contract paths before a proof request', async () => {
    const bridge = proofBridge();
    const upstream = createServer((_req, res) => res.end('never'));
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const port = (upstream.address() as { port: number }).port;
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(port)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: bridge.proof,
      signal: createCancellationToken(),
    });
    try {
      const path = `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`;
      expect((await fetch(path)).status).toBe(403);
      expect(
        (await fetch(path, { headers: { 'X-TPI-Git-Relay': secret, Authorization: 'Basic dTpw' } }))
          .status,
      ).toBe(401);
      expect(
        (
          await fetch(`http://127.0.0.1:${String(relay.port)}/other`, {
            headers: { 'X-TPI-Git-Relay': secret },
          })
        ).status,
      ).toBe(404);
      expect(bridge.calls()).toBe(0);
    } finally {
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  });

  it('rejects traversal, unexpected queries, and wrong Git media types before signing', async () => {
    const bridge = proofBridge();
    const upstream = createServer((_req, res) => res.end('never'));
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const port = (upstream.address() as { port: number }).port;
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(port)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: bridge.proof,
      signal: createCancellationToken(),
    });
    try {
      const base = `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git`;
      const headers = { 'X-TPI-Git-Relay': secret };
      expect(
        (await fetch(`${base}/info/refs?service=git-upload-pack&x=y`, { headers })).status,
      ).toBe(400);
      expect(
        (await fetch(`${base}/../evil/info/refs?service=git-upload-pack`, { headers })).status,
      ).not.toBe(200);
      expect(
        (
          await fetch(`${base}/git-receive-pack`, {
            method: 'POST',
            headers: { ...headers, 'Content-Type': 'application/json' },
            body: 'x',
          })
        ).status,
      ).toBe(415);
      expect(
        (
          await fetch(`${base}/info/refs?service=git-upload-pack`, {
            method: 'POST',
            headers: { ...headers, 'Content-Type': 'application/json' },
          })
        ).status,
      ).toBe(404);
      expect(bridge.calls()).toBe(0);
    } finally {
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  });

  it('rejects a backend origin that carries a pathname, including a bare slash', async () => {
    const base = {
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: proofBridge().proof,
      signal: createCancellationToken(),
    };
    await expect(
      startGitProofHttpProxy({ ...base, origin: 'http://127.0.0.1:18080/gateway' }),
    ).rejects.toThrow('Invalid fixed Git backend origin.');
    await expect(
      startGitProofHttpProxy({ ...base, origin: 'http://127.0.0.1:18080/' }),
    ).rejects.toThrow('Invalid fixed Git backend origin.');
    await expect(
      startGitProofHttpProxy({ ...base, origin: 'http://127.0.0.1:18080?x=1' }),
    ).rejects.toThrow('Invalid fixed Git backend origin.');
  });

  it('forwards the full inbound pathname, including the API prefix, to a clean loopback origin', async () => {
    let observedPath = '';
    const upstream = createServer((req, res) => {
      observedPath = req.url ?? '';
      res.end('ok');
    });
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const port = (upstream.address() as { port: number }).port;
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(port)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: proofBridge().proof,
      signal: createCancellationToken(),
    });
    try {
      const response = await fetch(
        `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
        { headers: { 'X-TPI-Git-Relay': secret } },
      );
      expect(response.status).toBe(200);
      expect(observedPath).toBe(
        `/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
      );
    } finally {
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  });

  it('rejects an invalid relay secret or listening port before it listens', async () => {
    const base = {
      origin: 'http://127.0.0.1:18080',
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: proofBridge().proof,
      signal: createCancellationToken(),
    };

    for (const overrides of [
      { bridgeSecret: 'a'.repeat(31) },
      { bridgeSecret: `${'a'.repeat(31)}!` },
      { listenPort: -1 },
      { listenPort: 65_536 },
      { listenPort: 1.5 },
    ]) {
      await expect(startGitProofHttpProxy({ ...base, ...overrides })).rejects.toThrow(
        'Invalid Git relay secret or port.',
      );
    }
  });

  it('answers 503 at the door when the session was already aborted', async () => {
    const rig = await relayRig(undefined, {
      signal: { aborted: true, onAbort: () => undefined },
    });
    try {
      const response = await fetch(rig.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });

      expect(response.status).toBe(503);
      expect(await response.text()).toBe('Git relay closed');
      expect(rig.bridge.calls()).toBe(0);
      expect(rig.upstreamCalls()).toBe(0);
    } finally {
      await rig.close();
    }
  });

  it('rejects methods and raw request targets before asking for device proof', async () => {
    const rig = await relayRig();
    try {
      const response = await fetch(rig.url(infoRefsPath), {
        method: 'PUT',
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(response.status).toBe(405);
      expect(await response.text()).toBe('Method not allowed');

      const basePath = `/api/practical-challenge/assessment/git/${sessionId}/repo.git`;
      const cases: Array<[string, number, string]> = [
        [
          `GET ${basePath}?x=1 HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nConnection: close\r\n\r\n`,
          400,
          'Unexpected query',
        ],
        [
          `GET ${basePath}/git-upload-pack HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nConnection: close\r\n\r\n`,
          404,
          'Not found',
        ],
        [
          `POST ${basePath} HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nConnection: close\r\n\r\n`,
          404,
          'Not found',
        ],
        [
          `GET http://evil.example/ HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nConnection: close\r\n\r\n`,
          400,
          'Bad request',
        ],
        [
          `GET //evil${infoRefsPath} HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nConnection: close\r\n\r\n`,
          400,
          'Bad request',
        ],
        [
          `POST ${receivePackPath} HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nContent-Type: application/x-git-receive-pack-request\r\nX-Assessment-Push-Trigger: STUDENT\r\nContent-Length: 1\r\nConnection: close\r\n\r\nx`,
          400,
          'Push trigger is assigned by the desktop relay',
        ],
        [
          `POST ${receivePackPath} HTTP/1.1\r\nHost: 127.0.0.1\r\nX-TPI-Git-Relay: ${secret}\r\nContent-Type: application/x-git-receive-pack-request\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n0\r\n\r\n`,
          400,
          'Transfer encoding unsupported',
        ],
      ];

      for (const [request, status, body] of cases) {
        const reply = await rawHttp(rig.relay.port, request);
        expect(reply.status, request).toBe(status);
        expect(reply.body, request).toBe(body);
      }

      expect(rig.bridge.calls()).toBe(0);
      expect(rig.upstreamCalls()).toBe(0);
    } finally {
      await rig.close();
    }
  });

  it('fails closed for a session-ended proof and for any other proof failure', async () => {
    const ended = await relayRig(undefined, {
      proof: {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () => Promise.resolve({ ok: false, failure: { kind: 'session-ended' } }),
      },
    });
    const unavailable = await relayRig(undefined, {
      proof: {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () => Promise.resolve({ ok: false, failure: { kind: 'unavailable' } }),
      },
    });
    try {
      const endedReply = await fetch(ended.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(endedReply.status).toBe(401);
      expect(await endedReply.text()).toBe('Device proof unavailable');

      const unavailableReply = await fetch(unavailable.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(unavailableReply.status).toBe(503);
      expect(await unavailableReply.text()).toBe('Device proof unavailable');
      expect(ended.upstreamCalls()).toBe(0);
      expect(unavailable.upstreamCalls()).toBe(0);
    } finally {
      await ended.close();
      await unavailable.close();
    }
  });

  it('rejects blank, multiline or throwing proof headers without forwarding', async () => {
    const blank = await relayRig(undefined, {
      proof: {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () =>
          Promise.resolve({
            ok: true,
            headers: {
              'X-Assessment-Challenge-Id': ' ',
              'X-Assessment-Install-Id': 'install-1',
              'X-Assessment-Device-Proof': 'signature-1',
            },
          }),
      },
    });
    const multiline = await relayRig(undefined, {
      proof: {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () =>
          Promise.resolve({
            ok: true,
            headers: {
              'X-Assessment-Challenge-Id': 'challenge-1',
              'X-Assessment-Install-Id': 'install-1',
              'X-Assessment-Device-Proof': 'signature\r\ninjected',
            },
          }),
      },
    });
    const throwing = await relayRig(undefined, {
      proof: {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () => Promise.reject(new Error('proof exploded')),
      },
    });
    try {
      for (const rig of [blank, multiline]) {
        const reply = await fetch(rig.url(infoRefsPath), {
          headers: { 'X-TPI-Git-Relay': secret },
        });
        expect(reply.status).toBe(503);
        expect(await reply.text()).toBe('Device proof unavailable');
        expect(rig.upstreamCalls()).toBe(0);
      }

      const reply = await fetch(throwing.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(reply.status).toBe(502);
      expect(await reply.text()).toBe('Git relay failure');
      expect(throwing.upstreamCalls()).toBe(0);
    } finally {
      await blank.close();
      await multiline.close();
      await throwing.close();
    }
  });

  it('rejects an unavailable, blank or multiline bearer before forwarding', async () => {
    const unavailable = await relayRig(undefined, {
      credentials: { token: () => Promise.reject(new Error('token exploded')) },
    });
    const blank = await relayRig(undefined, {
      credentials: { token: () => Promise.resolve(' ') },
    });
    const multiline = await relayRig(undefined, {
      credentials: { token: () => Promise.resolve('bearer\r\ninjected') },
    });
    try {
      for (const rig of [unavailable, blank, multiline]) {
        const reply = await fetch(rig.url(infoRefsPath), {
          headers: { 'X-TPI-Git-Relay': secret },
        });
        expect(reply.status).toBe(401);
        expect(await reply.text()).toBe('Session bearer unavailable');
        expect(rig.upstreamCalls()).toBe(0);
      }
    } finally {
      await unavailable.close();
      await blank.close();
      await multiline.close();
    }
  });

  it('refuses a backend redirect and a backend that cannot be reached', async () => {
    const redirecting = await relayRig((_req, res) => {
      res.writeHead(302, { Location: 'http://evil.example/' });
      res.end('moved');
    });
    const closedBackend = createServer();
    await new Promise<void>((resolve) => closedBackend.listen(0, '127.0.0.1', resolve));
    const closedPort = (closedBackend.address() as { port: number }).port;
    await new Promise<void>((resolve) => {
      closedBackend.close(() => {
        resolve();
      });
    });
    const unreachable = await relayRig(undefined, {
      origin: `http://127.0.0.1:${String(closedPort)}`,
    });
    try {
      const redirected = await fetch(redirecting.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(redirected.status).toBe(502);
      expect(await redirected.text()).toBe('Backend redirect refused');

      const unreachableReply = await fetch(unreachable.url(infoRefsPath), {
        headers: { 'X-TPI-Git-Relay': secret },
      });
      expect(unreachableReply.status).toBe(502);
      expect(await unreachableReply.text()).toBe('Git backend unavailable');
    } finally {
      await redirecting.close();
      await unreachable.close();
    }
  });

  it('generates a new 256-bit base64url relay secret per call', () => {
    const first = newGitRelaySecret();
    const second = newGitRelaySecret();

    expect(first).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(second).toMatch(/^[A-Za-z0-9_-]{43}$/);
    expect(first).not.toBe(second);
  });
});
