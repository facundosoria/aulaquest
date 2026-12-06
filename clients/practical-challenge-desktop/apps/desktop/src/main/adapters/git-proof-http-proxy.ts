import { randomBytes, timingSafeEqual } from 'node:crypto';
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import { request as httpsRequest } from 'node:https';
import { request as httpRequest } from 'node:http';
import type { Socket } from 'node:net';
import { URL } from 'node:url';
import { ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import type { DeviceProofBridge, SessionTokenAccessor } from '@tpi/core';

const MAX_HEADER_BYTES = 32 * 1024;
const CONNECT_TIMEOUT_MS = 10_000;
const REQUEST_TIMEOUT_MS = 120_000;
const MAX_BODY_BYTES = 512 * 1024 * 1024;
const ALLOWED_PATH =
  /^\/api\/practical-challenge\/assessment\/git\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\/repo\.git(?:\/info\/refs|\/git-(?:upload|receive)-pack)?$/;
const CLEAN_ORIGIN = /^[a-z][a-z0-9+.-]*:\/\/[^/?#]+$/i;
const PUSH_TRIGGER = 'X-Assessment-Push-Trigger';
const DEADLINE_UPLOAD = 'X-Assessment-Deadline-Upload';
const OPERATION_HEADER = 'x-tpi-operation';
const DEADLINE_HEADER = 'x-tpi-deadline-upload';
const RELAY_HEADER = 'x-tpi-git-relay';
const UPLOAD_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const GIT_CONTENT_TYPES = new Set([
  'application/x-git-upload-pack-request',
  'application/x-git-upload-pack-result',
  'application/x-git-receive-pack-request',
  'application/x-git-receive-pack-result',
]);
const ALLOWED_FORWARD_HEADERS = new Set([
  'accept',
  'content-encoding',
  'content-length',
  'content-type',
  'git-protocol',
  'pragma',
  'user-agent',
  OPERATION_HEADER,
  RELAY_HEADER,
]);
const API_PREFIX = '/api/practical-challenge';
/** Largest problem body the relay buffers to read its `type`. */
const MAX_PROBLEM_BYTES = 16 * 1024;

function isRequestCancelled(
  signal: GitProofHttpProxyOptions['signal'],
  req: IncomingMessage,
  res: ServerResponse,
): boolean {
  return signal.aborted || req.destroyed || res.destroyed;
}

/**
 * What the relay saw of one backend answer, before git did. Git's own stderr cannot tell a repository
 * the backend is still creating (503) from any other 503, so the relay reports it. `problemType` is
 * only read for a 503 or 409 `application/problem+json`; git still gets the same status and body.
 */
export interface GitBackendResponse {
  readonly status: number;
  /** Whole seconds of a numeric `Retry-After`; absent when missing or not a plain number. */
  readonly retryAfterSec?: number;
  readonly problemType?: string;
  /** The `code` extension member of the problem body (e.g. `PRACTICAL_ATTEMPT_NOT_ACTIVE`), when it is text. */
  readonly problemCode?: string;
}

export interface GitProofHttpProxyOptions {
  readonly origin: string;
  readonly sessionId: string;
  readonly bridgeSecret: string;
  readonly credentials: SessionTokenAccessor;
  readonly listenPort: number;
  readonly proof: DeviceProofBridge;
  readonly signal: { readonly aborted: boolean; onAbort(callback: () => void): void };
  readonly onPushTrigger?: (trigger: string | undefined) => void;
  /** Called once per backend answer, before it is forwarded. A throwing observer is ignored. */
  readonly onBackendResponse?: (response: GitBackendResponse) => void;
}

export interface GitProofHttpProxy {
  readonly port: number;
  close(): Promise<void>;
}

function reply(res: ServerResponse, status: number, text: string): void {
  res.statusCode = status;
  res.setHeader('Content-Type', 'text/plain; charset=utf-8');
  res.end(text);
}

function parseRetryAfter(value: string | string[] | undefined): number | undefined {
  if (typeof value !== 'string' || !/^\d{1,6}$/.test(value.trim())) return undefined;
  return Number(value.trim());
}

function isProblemJson(value: string | string[] | undefined): boolean {
  return typeof value === 'string' && /^application\/problem\+json\s*(?:;|$)/i.test(value);
}

/** The text `type` and `code` members of an RFC 9457 body; each is `undefined` when absent or not text. */
function problemOf(body: Buffer): { type?: string; code?: string } {
  try {
    const parsed = JSON.parse(body.toString('utf8')) as { type?: unknown; code?: unknown } | null;
    return {
      ...(typeof parsed?.type === 'string' ? { type: parsed.type } : {}),
      ...(typeof parsed?.code === 'string' ? { code: parsed.code } : {}),
    };
  } catch {
    return {};
  }
}

/**
 * Reads a small problem body, tells the observer its `type` and forwards the very same bytes to git.
 * An encoded body is forwarded as is, just without a `type`; one over the cap is dropped (git only
 * needs the status).
 */
function bufferProblem(
  answer: IncomingMessage,
  res: ServerResponse,
  status: number,
  observe: (problem: { type?: string; code?: string }) => void,
): void {
  const chunks: Buffer[] = [];
  let size = 0;
  answer.on('data', (chunk: Buffer) => {
    size += chunk.length;
    if (size <= MAX_PROBLEM_BYTES) chunks.push(chunk);
  });
  answer.once('error', () => {
    res.destroy();
  });
  answer.once('end', () => {
    const body = Buffer.concat(chunks);
    const readable = size <= MAX_PROBLEM_BYTES && answer.headers['content-encoding'] === undefined;
    observe(readable ? problemOf(body) : {});
    // Git hung up while the body was being read: nothing is left to forward to.
    if (res.destroyed) return;
    const headers = { ...answer.headers };
    delete headers['transfer-encoding'];
    headers['content-length'] = String(size <= MAX_PROBLEM_BYTES ? body.length : 0);
    res.writeHead(status, answer.statusMessage, headers);
    res.end(size <= MAX_PROBLEM_BYTES ? body : undefined);
  });
}

function tokenEqual(given: string | undefined, expected: string): boolean {
  if (given === undefined) return false;
  const left = Buffer.from(given);
  const right = Buffer.from(expected);
  return left.length === right.length && timingSafeEqual(left, right);
}

export async function startGitProofHttpProxy(
  options: GitProofHttpProxyOptions,
): Promise<GitProofHttpProxy> {
  const origin = new URL(options.origin);
  if (
    !['http:', 'https:'].includes(origin.protocol) ||
    origin.username ||
    origin.password ||
    !CLEAN_ORIGIN.test(options.origin)
  ) {
    throw new Error('Invalid fixed Git backend origin.');
  }
  const secret = options.bridgeSecret;
  if (
    !/^[A-Za-z0-9_-]{32,128}$/.test(secret) ||
    !Number.isInteger(options.listenPort) ||
    options.listenPort < 0 ||
    options.listenPort > 65535
  )
    throw new Error('Invalid Git relay secret or port.');
  const server: Server = createServer(
    { maxHeaderSize: MAX_HEADER_BYTES, requestTimeout: REQUEST_TIMEOUT_MS, headersTimeout: 15_000 },
    (req, res) => {
      void (async () => {
        if (options.signal.aborted) {
          reply(res, 503, 'Git relay closed');
          return;
        }
        // TODO(security): this app-owned loopback bridge is temporarily the sole bounded channel
        // from an otherwise network:none clone container to the assessment gateway. Keep the
        // origin fixed, restrict endpoints/methods below, and remove it only after the engine has
        // a supported per-container relay/network policy with equivalent isolation.
        if (!tokenEqual(req.headers['x-tpi-git-relay'] as string | undefined, secret)) {
          reply(res, 403, 'Forbidden');
          return;
        }
        if (req.headers.authorization !== undefined) {
          reply(res, 401, 'Client auth unsupported');
          return;
        }
        const pushTriggerValues: string[] = [];
        const deadlineUploadValues: string[] = [];
        const operationValues: string[] = [];
        for (let index = 0; index < req.rawHeaders.length; index += 2) {
          const name = req.rawHeaders[index];
          const value = req.rawHeaders[index + 1];
          if (name?.toLowerCase() === PUSH_TRIGGER.toLowerCase() && value !== undefined)
            pushTriggerValues.push(value);
          if (name?.toLowerCase() === DEADLINE_HEADER && value !== undefined)
            deadlineUploadValues.push(value);
          if (name?.toLowerCase() === OPERATION_HEADER && value !== undefined)
            operationValues.push(value);
        }
        if (pushTriggerValues.length > 1) {
          reply(res, 400, 'Ambiguous push trigger');
          return;
        }
        // The upload claim is app-owned state: a client request never carries the backend header.
        if (req.headers[DEADLINE_UPLOAD.toLowerCase()] !== undefined) {
          reply(res, 400, 'Deadline upload is assigned by the desktop relay');
          return;
        }
        if (deadlineUploadValues.length > 1) {
          reply(res, 400, 'Ambiguous deadline upload');
          return;
        }
        const deadlineUploadId = deadlineUploadValues[0];
        if (deadlineUploadId !== undefined && !UPLOAD_ID.test(deadlineUploadId)) {
          reply(res, 400, 'Invalid deadline upload');
          return;
        }
        if (!['GET', 'POST'].includes(req.method ?? '')) {
          reply(res, 405, 'Method not allowed');
          return;
        }
        let incoming: URL;
        try {
          const rawUrl = req.url ?? '/';
          if (
            !rawUrl.startsWith('/') ||
            rawUrl.startsWith('//') ||
            /[\\%\0]/.test(rawUrl) ||
            rawUrl.includes('#')
          ) {
            reply(res, 400, 'Bad request');
            return;
          }
          incoming = new URL(rawUrl, 'http://127.0.0.1');
        } catch {
          reply(res, 400, 'Bad request');
          return;
        }
        if (incoming.search && incoming.pathname.endsWith('/info/refs')) {
          if (
            incoming.search !== '?service=git-upload-pack' &&
            incoming.search !== '?service=git-receive-pack'
          ) {
            reply(res, 400, 'Invalid Git service');
            return;
          }
        } else if (incoming.search) {
          reply(res, 400, 'Unexpected query');
          return;
        }
        const sessionPath = `${API_PREFIX}/assessment/git/${options.sessionId}/repo.git/`;
        const backendPath = incoming.pathname;
        if (
          incoming.pathname !== (req.url ?? '').split('?')[0] ||
          !incoming.pathname.startsWith(`${API_PREFIX}/`) ||
          !ALLOWED_PATH.test(incoming.pathname) ||
          !incoming.pathname.includes(sessionPath)
        ) {
          reply(res, 404, 'Not found');
          return;
        }
        if (req.method === 'GET' && !incoming.pathname.endsWith('/info/refs')) {
          reply(res, 404, 'Not found');
          return;
        }
        if (
          req.method === 'POST' &&
          !incoming.pathname.endsWith('/git-upload-pack') &&
          !incoming.pathname.endsWith('/git-receive-pack')
        ) {
          reply(res, 404, 'Not found');
          return;
        }
        if (incoming.pathname.endsWith('/git-receive-pack') && pushTriggerValues.length === 1) {
          reply(res, 400, 'Push trigger is assigned by the desktop relay');
          return;
        }
        // A claim rides only the registered final push: the receive advertisement Git reads before it
        // and the receive-pack that carries the sealed commit. Any other route is refused, not stripped.
        const receiveAdvertisement =
          req.method === 'GET' &&
          incoming.pathname.endsWith('/info/refs') &&
          incoming.search === '?service=git-receive-pack';
        const receivePack =
          req.method === 'POST' && incoming.pathname.endsWith('/git-receive-pack');
        if (deadlineUploadId !== undefined && !receiveAdvertisement && !receivePack) {
          reply(res, 400, 'Deadline upload is scoped to the final push');
          return;
        }
        // A claim rides the DEADLINE-armed final push. Both refusals happen before any proof is signed.
        if (receivePack) {
          const requestedOperation = operationValues[0];
          if (
            deadlineUploadId !== undefined &&
            requestedOperation !== undefined &&
            requestedOperation !== 'DEADLINE'
          ) {
            reply(res, 400, 'Deadline upload requires the final push trigger');
            return;
          }
          if (deadlineUploadId === undefined && requestedOperation === 'DEADLINE') {
            reply(res, 400, 'Deadline push without an upload claim');
            return;
          }
        }
        const expectedContentType = incoming.pathname.endsWith('/git-upload-pack')
          ? 'application/x-git-upload-pack-request'
          : incoming.pathname.endsWith('/git-receive-pack')
            ? 'application/x-git-receive-pack-request'
            : undefined;
        const suppliedContentType = req.headers['content-type'];
        if (
          (!incoming.pathname.endsWith('/info/refs') && expectedContentType === undefined) ||
          (incoming.pathname.endsWith('/info/refs') && suppliedContentType !== undefined) ||
          (expectedContentType !== undefined && suppliedContentType !== expectedContentType) ||
          (suppliedContentType !== undefined &&
            (typeof suppliedContentType !== 'string' ||
              !GIT_CONTENT_TYPES.has(suppliedContentType)))
        ) {
          reply(res, 415, 'Unsupported Git content type');
          return;
        }
        if (
          req.headers['content-length'] !== undefined &&
          !/^\d+$/.test(req.headers['content-length'])
        ) {
          reply(res, 400, 'Invalid content length');
          return;
        }
        if (req.headers['transfer-encoding'] !== undefined) {
          reply(res, 400, 'Transfer encoding unsupported');
          return;
        }
        const contentLength = Number(req.headers['content-length'] ?? 0);
        if (!Number.isSafeInteger(contentLength) || contentLength > MAX_BODY_BYTES) {
          reply(res, 413, 'Git request too large');
          return;
        }

        const result = await options.proof.proofHeaders(options.sessionId);
        if (isRequestCancelled(options.signal, req, res)) {
          if (!res.destroyed && !res.writableEnded) reply(res, 503, 'Git relay closed');
          return;
        }
        if (!result.ok) {
          reply(
            res,
            result.failure.kind === 'session-ended' ? 401 : 503,
            'Device proof unavailable',
          );
          return;
        }
        if (
          result.headers['X-Assessment-Challenge-Id'].trim() === '' ||
          result.headers['X-Assessment-Install-Id'].trim() === '' ||
          result.headers['X-Assessment-Device-Proof'].trim() === '' ||
          Object.values(result.headers).some((value: string) => /[\r\n]/.test(value))
        ) {
          reply(res, 503, 'Device proof unavailable');
          return;
        }
        let bearerToken: string;
        try {
          bearerToken = await options.credentials.token(60_000);
        } catch {
          if (isRequestCancelled(options.signal, req, res)) {
            if (!res.destroyed && !res.writableEnded) reply(res, 503, 'Git relay closed');
            return;
          }
          reply(res, 401, 'Session bearer unavailable');
          return;
        }
        if (isRequestCancelled(options.signal, req, res)) {
          if (!res.destroyed && !res.writableEnded) reply(res, 503, 'Git relay closed');
          return;
        }
        if (bearerToken.trim() === '' || /[\r\n]/.test(bearerToken)) {
          reply(res, 401, 'Session bearer unavailable');
          return;
        }
        const target = new URL(`${backendPath}${incoming.search}`, origin);
        if (target.origin !== origin.origin || target.username || target.password) {
          reply(res, 400, 'Invalid backend destination');
          return;
        }
        const transport = target.protocol === 'https:' ? httpsRequest : httpRequest;
        const headers: Record<string, string | number> = {};
        for (const [key, value] of Object.entries(req.headers)) {
          if (value !== undefined && ALLOWED_FORWARD_HEADERS.has(key))
            headers[key] = Array.isArray(value) ? value.join(', ') : value;
        }
        headers.host = target.host;
        headers.connection = 'close';
        const operation = headers[OPERATION_HEADER];
        delete headers['x-tpi-operation'];
        delete headers['x-tpi-git-relay'];
        headers.authorization = `Bearer ${bearerToken}`;
        headers[ASSESSMENT_CONTRACT_HEADER] = ASSESSMENT_CONTRACT_VERSION;
        headers['X-Assessment-Challenge-Id'] = result.headers['X-Assessment-Challenge-Id'];
        headers['X-Assessment-Install-Id'] = result.headers['X-Assessment-Install-Id'];
        headers['X-Assessment-Device-Proof'] = result.headers['X-Assessment-Device-Proof'];
        if (req.method === 'POST' && incoming.pathname.endsWith('/git-receive-pack')) {
          const requestedTrigger = typeof operation === 'string' ? operation : '';
          headers[PUSH_TRIGGER] =
            deadlineUploadId === undefined &&
            (requestedTrigger === 'STUDENT' || requestedTrigger === 'AUTO_PERIODIC')
              ? requestedTrigger
              : 'SUBMIT';
          delete headers['x-tpi-operation'];
        }
        // Only the app-owned claim reaches the backend, and only where it is scoped.
        if (deadlineUploadId !== undefined) headers[DEADLINE_UPLOAD] = deadlineUploadId;
        const upstream = transport(
          {
            protocol: target.protocol,
            hostname: target.hostname,
            port: target.port || undefined,
            method: req.method,
            path: `${target.pathname}${target.search}`,
            headers,
            timeout: CONNECT_TIMEOUT_MS,
            agent: false,
          },
          (answer) => {
            if ([301, 302, 303, 307, 308].includes(answer.statusCode ?? 0)) {
              answer.resume();
              reply(res, 502, 'Backend redirect refused');
              return;
            }
            const status = answer.statusCode ?? 502;
            const retryAfterSec = parseRetryAfter(answer.headers['retry-after']);
            const observed = (problem: { type?: string; code?: string } = {}): void => {
              try {
                options.onBackendResponse?.({
                  status,
                  ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
                  ...(problem.type === undefined ? {} : { problemType: problem.type }),
                  ...(problem.code === undefined ? {} : { problemCode: problem.code }),
                });
              } catch {
                // The observer is advisory: it never breaks the relay.
              }
            };
            if (
              (status === 503 || status === 409) &&
              isProblemJson(answer.headers['content-type'])
            ) {
              bufferProblem(answer, res, status, (problem) => {
                observed(problem);
              });
              return;
            }
            observed();
            res.writeHead(status, answer.statusMessage, answer.headers);
            answer.pipe(res);
          },
        );
        let upstreamTimer: ReturnType<typeof setTimeout> | undefined = setTimeout(
          () => upstream.destroy(new Error('timeout')),
          REQUEST_TIMEOUT_MS,
        );
        const clearUpstreamTimer = (): void => {
          if (upstreamTimer !== undefined) clearTimeout(upstreamTimer);
          upstreamTimer = undefined;
        };
        upstream.once('response', (answer) => {
          answer.once('end', clearUpstreamTimer);
          answer.once('close', clearUpstreamTimer);
        });
        upstream.once('close', clearUpstreamTimer);
        upstream.on('timeout', () => upstream.destroy(new Error('timeout')));
        upstream.on('error', () => {
          if (!res.headersSent) reply(res, 502, 'Git backend unavailable');
          else res.destroy();
        });
        req.once('aborted', () => upstream.destroy());
        res.once('close', () => {
          if (!res.writableEnded) upstream.destroy();
        });
        req.pipe(upstream);
      })().catch(() => {
        if (!res.headersSent) reply(res, 502, 'Git relay failure');
        else res.destroy();
      });
    },
  );
  server.maxConnections = 8;
  server.keepAliveTimeout = 1_000;
  server.requestTimeout = REQUEST_TIMEOUT_MS;
  server.headersTimeout = 15_000;
  const sockets = new Set<Socket>();
  server.on('connection', (socket) => {
    sockets.add(socket);
    socket.once('close', () => sockets.delete(socket));
  });
  let closing: Promise<void> | undefined;
  const close = (): Promise<void> => {
    if (closing !== undefined) return closing;
    closing = new Promise((resolve) => {
      server.close(() => {
        resolve();
      });
      for (const socket of sockets) socket.destroy();
    });
    return closing;
  };
  options.signal.onAbort(() => {
    void close();
  });
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen({ host: '127.0.0.1', port: options.listenPort }, resolve);
  });
  const address = server.address();
  if (!address || typeof address === 'string') throw new Error('Git relay failed to bind.');
  return { port: address.port, close };
}

export const newGitRelaySecret = (): string => randomBytes(32).toString('base64url');
