import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import { readFile, realpath, stat } from 'node:fs/promises';
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import type { Socket } from 'node:net';
import { extname, isAbsolute, join, relative, sep } from 'node:path';
import type { WebIpcBus } from './web-ipc-bus';

const COOKIE_NAME = 'tpi_ui';
const DEFAULT_MAX_BODY_BYTES = 1024 * 1024;
const DEFAULT_HEARTBEAT_MS = 15_000;
const DEFAULT_MAX_SESSIONS = 8;
const API_PREFIX = '/api/';
const CONTENT_TYPES: Readonly<Record<string, string>> = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
};

/** The part of the web bus the server needs. */
export type WebServerBus = Pick<WebIpcBus, 'invoke' | 'hasChannel' | 'subscribe'>;

export interface WebServerDeps {
  readonly bus: WebServerBus;
  /** Absolute directory with the built renderer (`index.html` at its top). */
  readonly rendererRoot: string;
  /** Defaults to 32 random bytes as hex. */
  readonly generateToken?: () => string;
  /** Defaults to 24 random bytes as hex. */
  readonly generateSessionId?: () => string;
  /** The only channels reachable over HTTP (the caller passes the `IPC_CHANNELS` values). */
  readonly allowedChannels: ReadonlySet<string>;
  /**
   * The port the browser uses. Behind `docker -p 127.0.0.1:P:Q` it differs from the listening port,
   * and the `Host`/`Origin` checks must follow what the browser sends. Defaults to the listen port.
   */
  readonly publicPort?: number;
  /** Defaults to 1 MiB. */
  readonly maxBodyBytes?: number;
  /** Maximum request body bytes per channel; a listed channel uses its own limit instead of `maxBodyBytes`. */
  readonly bodyLimits?: Readonly<Record<string, number>>;
  /** Interval of the SSE `: ping` comment; defaults to 15 s. */
  readonly heartbeatMs?: number;
  /** Open sessions kept before the oldest is dropped; defaults to 8. */
  readonly maxSessions?: number;
  /**
   * Logs in to the open IDE and returns where to send the browser plus the editor cookie, or
   * `undefined` when there is no IDE. Absent in builds without a browser editor.
   */
  readonly ideLogin?: () => Promise<IdeLogin | undefined>;
}

export interface IdeLogin {
  readonly url: string;
  /** A complete `Set-Cookie` header value for the editor origin. */
  readonly setCookie: string;
}

export interface ListeningWebServer {
  readonly port: number;
  readonly address: string;
  readonly token: string;
  /** `http://127.0.0.1:<publicPort>/?t=<token>`; the port defaults to the configured public port. */
  accessUrl(publicPort?: number): string;
  close(): Promise<void>;
}

export interface WebServer {
  listen(options: { port: number; host?: string }): Promise<ListeningWebServer>;
}

/** Composes the URL a student opens; the token is exchanged for a cookie on the first request. */
export function buildAccessUrl(publicPort: number, token: string): string {
  return `http://127.0.0.1:${publicPort}/?t=${token}`;
}

function digest(value: string): Buffer {
  return createHash('sha256').update(value).digest();
}

/** Constant-time comparison that does not leak the length either (both sides are hashed). */
function tokenEqual(given: string | null, expected: string): boolean {
  if (given === null) return false;
  return timingSafeEqual(digest(given), digest(expected));
}

function parseCookies(header: string | undefined): string[] {
  if (header === undefined) return [];
  const values: string[] = [];
  for (const part of header.split(';')) {
    const index = part.indexOf('=');
    if (index > 0 && part.slice(0, index).trim() === COOKIE_NAME) {
      values.push(part.slice(index + 1).trim());
    }
  }
  return values;
}

/** True when `target` is strictly inside `root`; safe for a root of `/` or one ending in a separator. */
export function isInside(root: string, target: string): boolean {
  const rel = relative(root, target);
  return rel !== '' && rel !== '..' && !rel.startsWith(`..${sep}`) && !isAbsolute(rel);
}

/** Errno codes that mean the requested path does not name a servable file. */
const NOT_FOUND_CODES = new Set(['ENOENT', 'ENOTDIR', 'ELOOP', 'ENAMETOOLONG']);

/** Only `http://127.0.0.1:<port>/` or `http://localhost:<port>/`: never redirect to another host. */
function isEditorUrl(value: string): boolean {
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return false;
  }
  return (
    url.protocol === 'http:' &&
    (url.hostname === '127.0.0.1' || url.hostname === 'localhost') &&
    url.port !== '' &&
    url.pathname === '/' &&
    url.username === '' &&
    url.password === '' &&
    url.search === '' &&
    url.hash === '' &&
    value === url.href
  );
}

function isClosed(res: ServerResponse): boolean {
  return res.destroyed || res.writableEnded;
}

function sendText(res: ServerResponse, status: number, text: string): void {
  res.statusCode = status;
  res.setHeader('Content-Type', 'text/plain; charset=utf-8');
  res.end(text);
}

function sendJson(res: ServerResponse, status: number, value: unknown): void {
  res.statusCode = status;
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.end(JSON.stringify(value));
}

function hostCount(req: IncomingMessage): number {
  let count = 0;
  for (let i = 0; i < req.rawHeaders.length; i += 2) {
    if (req.rawHeaders[i]?.toLowerCase() === 'host') count += 1;
  }
  return count;
}

function isJsonContentType(header: string | undefined): boolean {
  return (
    header !== undefined && (header.split(';')[0] ?? '').trim().toLowerCase() === 'application/json'
  );
}

type BodyResult = { ok: true; body: string } | { ok: false; reason: 'too-large' | 'aborted' };

function readBody(req: IncomingMessage, limit: number): Promise<BodyResult> {
  return new Promise((resolve) => {
    const declared = Number(req.headers['content-length']);
    if (Number.isFinite(declared) && declared > limit) {
      resolve({ ok: false, reason: 'too-large' });
      return;
    }
    const chunks: Buffer[] = [];
    let size = 0;
    let settled = false;
    const onData = (chunk: Buffer): void => {
      size += chunk.length;
      // Stop accumulating as soon as the limit is crossed; the rest is discarded by the caller.
      if (size > limit) {
        chunks.length = 0;
        settle({ ok: false, reason: 'too-large' });
        return;
      }
      chunks.push(chunk);
    };
    const onEnd = (): void => {
      settle({ ok: true, body: Buffer.concat(chunks).toString('utf8') });
    };
    const onAbort = (): void => {
      settle({ ok: false, reason: 'aborted' });
    };
    // Resolves once and detaches every body listener, so late chunks cannot settle it again.
    const settle = (result: BodyResult): void => {
      if (settled) return;
      settled = true;
      req.off('data', onData);
      req.off('end', onEnd);
      req.off('error', onAbort);
      req.off('close', onAbort);
      // A late socket error must not become an unhandled 'error' event on the request.
      req.on('error', () => undefined);
      resolve(result);
    };
    req.on('data', onData);
    req.on('end', onEnd);
    req.on('error', onAbort);
    req.on('close', onAbort);
  });
}

export function createWebServer(deps: WebServerDeps): WebServer {
  const generateToken = deps.generateToken ?? (() => demo-GHr3nQlnc2Y7G6sVT7AHygCv8P);
  const generateSessionId = deps.generateSessionId ?? (() => demo-Ush0gKhsaXzSurgjdqyVOgmJGV);
  const maxBodyBytes = deps.maxBodyBytes ?? DEFAULT_MAX_BODY_BYTES;
  const bodyLimits = new Map(Object.entries(deps.bodyLimits ?? {}));
  const heartbeatMs = deps.heartbeatMs ?? DEFAULT_HEARTBEAT_MS;
  const maxSessions = deps.maxSessions ?? DEFAULT_MAX_SESSIONS;

  return {
    async listen({ port, host = '127.0.0.1' }) {
      const token = generateToken();
      // A Set iterates in insertion order, so the first entry is always the oldest session.
      const sessions = new Set<string>();
      const streams = new Set<ServerResponse>();
      const sockets = new Set<Socket>();
      let publicPort = deps.publicPort ?? port;

      const hasSession = (req: IncomingMessage): boolean =>
        parseCookies(req.headers.cookie).some((id) => sessions.has(id));

      const openSession = (): string => {
        const id = generateSessionId();
        sessions.add(id);
        while (sessions.size > maxSessions) {
          const oldest = sessions.values().next().value;
          if (oldest === undefined) break;
          sessions.delete(oldest);
        }
        return id;
      };

      const serveStatic = async (res: ServerResponse, rawPath: string): Promise<void> => {
        let decoded: string;
        try {
          decoded = decodeURIComponent(rawPath);
        } catch {
          sendText(res, 404, 'Not found');
          return;
        }
        if (!decoded.startsWith('/') || decoded.includes('\0') || decoded.includes('\\')) {
          sendText(res, 404, 'Not found');
          return;
        }
        const segments = decoded.split('/').filter((segment) => segment !== '');
        if (segments.some((segment) => segment === '..' || segment === '.')) {
          sendText(res, 404, 'Not found');
          return;
        }
        try {
          const root = await realpath(deps.rendererRoot);
          const target = await realpath(
            join(root, ...(segments.length === 0 ? ['index.html'] : segments)),
          );
          // A symlink may point anywhere: the resolved file must still live under the root.
          if (!isInside(root, target)) {
            sendText(res, 404, 'Not found');
            return;
          }
          if (!(await stat(target)).isFile()) {
            sendText(res, 404, 'Not found');
            return;
          }
          const content = await readFile(target);
          if (isClosed(res)) return;
          res.statusCode = 200;
          res.setHeader(
            'Content-Type',
            CONTENT_TYPES[extname(target).toLowerCase()] ?? 'application/octet-stream',
          );
          res.end(content);
        } catch (error) {
          // The client may have gone away mid-read; there is nobody left to answer.
          if (isClosed(res)) return;
          const code = (error as NodeJS.ErrnoException | undefined)?.code;
          if (code !== undefined && NOT_FOUND_CODES.has(code)) sendText(res, 404, 'Not found');
          else if (res.headersSent) res.destroy();
          else sendText(res, 500, 'Internal error');
        }
      };

      const handleApi = async (
        req: IncomingMessage,
        res: ServerResponse,
        rawChannel: string,
        origin: string,
      ): Promise<void> => {
        if (req.method !== 'POST') {
          sendText(res, 405, 'Method not allowed');
          return;
        }
        if (req.headers.origin !== origin) {
          sendText(res, 403, 'Forbidden');
          return;
        }
        if (!isJsonContentType(req.headers['content-type'])) {
          sendText(res, 415, 'Unsupported media type');
          return;
        }
        let channel: string;
        try {
          channel = decodeURIComponent(rawChannel);
        } catch {
          sendText(res, 404, 'Not found');
          return;
        }
        if (!deps.allowedChannels.has(channel) || !deps.bus.hasChannel(channel)) {
          sendText(res, 404, 'Not found');
          return;
        }
        const read = await readBody(req, bodyLimits.get(channel) ?? maxBodyBytes);
        if (!read.ok) {
          if (read.reason === 'too-large') {
            // Close the connection once the reply is out instead of draining an oversized upload.
            res.setHeader('Connection', 'close');
            res.once('finish', () => req.destroy());
            sendText(res, 413, 'Payload too large');
          }
          return;
        }
        let args: unknown[];
        try {
          const parsed: unknown = JSON.parse(read.body);
          if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
            throw new Error('shape');
          }
          const candidate = (parsed as { args?: unknown }).args;
          if (candidate === undefined) args = [];
          else if (Array.isArray(candidate)) args = candidate;
          else throw new Error('shape');
        } catch {
          sendText(res, 400, 'Bad request');
          return;
        }
        let payload: string;
        try {
          const result = await deps.bus.invoke(channel, args);
          // Serialise before replying so an unserialisable result becomes a 500, not a hang.
          try {
            payload = JSON.stringify({ ok: true, result: result ?? null });
          } catch {
            sendJson(res, 500, { ok: false, error: 'Internal error' });
            return;
          }
        } catch (error) {
          const message =
            error instanceof Error && error.message !== '' ? error.message : 'Internal error';
          // Only the message leaves the process, never the stack.
          sendJson(res, 500, { ok: false, error: message });
          return;
        }
        res.statusCode = 200;
        res.setHeader('Content-Type', 'application/json; charset=utf-8');
        res.end(payload);
      };

      const handleEvents = (req: IncomingMessage, res: ServerResponse, origin: string): void => {
        if (req.method !== 'GET') {
          sendText(res, 405, 'Method not allowed');
          return;
        }
        if (req.headers.origin !== undefined && req.headers.origin !== origin) {
          sendText(res, 403, 'Forbidden');
          return;
        }
        // A long-lived stream must not be cut by the idle socket timeout.
        req.socket.setTimeout(0);
        res.statusCode = 200;
        res.setHeader('Content-Type', 'text/event-stream');
        res.setHeader('Connection', 'keep-alive');
        streams.add(res);
        const live: { timer?: NodeJS.Timeout; unsubscribe?: () => void } = {};
        let cleaned = false;
        // Idempotent: close, error, a failed write and server shutdown may all land here.
        const cleanup = (): void => {
          if (cleaned) return;
          cleaned = true;
          if (live.timer !== undefined) clearInterval(live.timer);
          live.unsubscribe?.();
          streams.delete(res);
          if (!res.writableEnded && !res.destroyed) {
            try {
              res.end();
            } catch {
              // The stream is gone either way.
            }
          }
        };
        const writeFrame = (frame: string): void => {
          if (cleaned) return;
          if (res.writableEnded || res.destroyed || !res.writable) {
            cleanup();
            return;
          }
          try {
            res.write(frame);
          } catch {
            cleanup();
          }
        };
        res.on('error', cleanup);
        req.on('error', cleanup);
        res.once('close', cleanup);
        live.unsubscribe = deps.bus.subscribe((channel, payload) => {
          let data: string;
          try {
            data = JSON.stringify(payload ?? null);
          } catch {
            return;
          }
          writeFrame(`event: ${channel}\ndata: ${data}\n\n`);
        });
        live.timer = setInterval(() => {
          writeFrame(': ping\n\n');
        }, heartbeatMs);
        live.timer.unref();
        // Last, so a failing first write finds the subscription and timer to tear down.
        writeFrame('retry: 2000\n\n');
      };

      const handleIdeOpen = async (
        req: IncomingMessage,
        res: ServerResponse,
        origin: string,
      ): Promise<void> => {
        if (req.method !== 'GET') {
          sendText(res, 405, 'Method not allowed');
          return;
        }
        // A top-level navigation carries no Origin; a present one must still be ours.
        if (req.headers.origin !== undefined && req.headers.origin !== origin) {
          sendText(res, 403, 'Forbidden');
          return;
        }
        let prepared: IdeLogin | undefined;
        try {
          prepared = await deps.ideLogin?.();
        } catch {
          sendText(res, 502, 'Bad gateway');
          return;
        }
        if (prepared === undefined) {
          sendText(res, 404, 'IDE not available');
          return;
        }
        if (!isEditorUrl(prepared.url)) {
          sendText(res, 502, 'Bad gateway');
          return;
        }
        try {
          // A second Set-Cookie: the UI session cookie is never overwritten.
          res.appendHeader('Set-Cookie', prepared.setCookie);
        } catch {
          sendText(res, 502, 'Bad gateway');
          return;
        }
        res.statusCode = 302;
        res.setHeader('Location', prepared.url);
        res.end();
      };

      const handle = async (req: IncomingMessage, res: ServerResponse): Promise<void> => {
        res.setHeader('Cache-Control', 'no-store');
        res.setHeader('X-Content-Type-Options', 'nosniff');
        res.setHeader('Referrer-Policy', 'no-referrer');
        res.setHeader('Cross-Origin-Resource-Policy', 'same-origin');
        // Browsers ignore `frame-ancestors` in a <meta> CSP, so framing is refused here, on every
        // response; X-Frame-Options covers browsers without CSP frame-ancestors.
        res.setHeader('Content-Security-Policy', "frame-ancestors 'none'");
        res.setHeader('X-Frame-Options', 'DENY');

        const hostHeader = req.headers.host;
        const allowedHosts = [`127.0.0.1:${publicPort}`, `localhost:${publicPort}`];
        if (
          hostCount(req) !== 1 ||
          hostHeader === undefined ||
          !allowedHosts.includes(hostHeader)
        ) {
          sendText(res, 421, 'Misdirected request');
          return;
        }
        if (hostHeader !== `127.0.0.1:${publicPort}`) {
          // `localhost` is only a way in: the UI and the editor cookies are host-only, so both
          // must live on one hostname. Bounce GETs to the fixed canonical host without a cookie.
          const target = req.url ?? '';
          if (req.method !== 'GET') {
            sendText(res, 421, 'Misdirected request');
            return;
          }
          if (!target.startsWith('/')) {
            sendText(res, 404, 'Not found');
            return;
          }
          res.statusCode = 302;
          res.setHeader('Location', `http://127.0.0.1:${publicPort}${target}`);
          res.end();
          return;
        }
        const origin = `http://${hostHeader}`;
        if (req.method !== 'GET' && req.method !== 'POST') {
          sendText(res, 405, 'Method not allowed');
          return;
        }
        const url = req.url ?? '';
        if (!url.startsWith('/')) {
          sendText(res, 404, 'Not found');
          return;
        }
        const queryStart = url.indexOf('?');
        const path = queryStart === -1 ? url : url.slice(0, queryStart);
        const query = new URLSearchParams(queryStart === -1 ? '' : url.slice(queryStart + 1));

        if (req.method === 'GET' && path === '/' && query.has('t')) {
          if (tokenEqual(query.get('t'), token)) {
            // The token stays valid for the lifetime of the server so the link can be reopened.
            res.statusCode = 302;
            res.setHeader(
              'Set-Cookie',
              `${COOKIE_NAME}=${openSession()}; HttpOnly; SameSite=Strict; Path=/`,
            );
            res.setHeader('Location', '/');
            res.end();
            return;
          }
        }
        if (!hasSession(req)) {
          sendText(res, 401, 'Unauthorized');
          return;
        }
        if (path === '/events') {
          handleEvents(req, res, origin);
        } else if (path === '/ide/open') {
          await handleIdeOpen(req, res, origin);
        } else if (path.startsWith(API_PREFIX)) {
          await handleApi(req, res, path.slice(API_PREFIX.length), origin);
        } else if (req.method === 'GET') {
          await serveStatic(res, path);
        } else {
          sendText(res, 405, 'Method not allowed');
        }
      };

      const server: Server = createServer((req, res) => {
        handle(req, res).catch(() => {
          if (isClosed(res)) return;
          if (!res.headersSent) sendText(res, 500, 'Internal error');
          else res.end();
        });
      });
      server.on('connection', (socket: Socket) => {
        sockets.add(socket);
        socket.once('close', () => sockets.delete(socket));
      });

      await new Promise<void>((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, host, () => {
          server.off('error', reject);
          resolve();
        });
      });
      const address = server.address();
      const actualPort = typeof address === 'object' && address !== null ? address.port : port;
      publicPort = deps.publicPort ?? actualPort;
      let closing: Promise<void> | null = null;

      return {
        port: actualPort,
        address: host,
        token,
        accessUrl: (override) => buildAccessUrl(override ?? publicPort, token),
        close() {
          closing ??= new Promise<void>((resolve) => {
            for (const stream of streams) stream.end();
            streams.clear();
            server.close(() => {
              resolve();
            });
            for (const socket of sockets) socket.destroy();
          });
          return closing;
        },
      };
    },
  };
}
