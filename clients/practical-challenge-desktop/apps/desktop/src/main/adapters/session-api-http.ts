import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  REQUEST_ID_HEADER,
  exchangePath,
  exchangeRequestToWire,
  exchangeResponseFromWire,
  exchangeResponseSchema,
  logoutPath,
  problemSlugOf,
  revocationReasonOf,
  refreshPath,
  refreshRequestToWire,
  refreshResponseFromWire,
  refreshResponseSchema,
  sessionHeartbeatPath,
  sessionLifecycleStatusFromWire,
  sessionLifecycleStatusPath,
  sessionLifecycleStatusSchema,
  sessionReadyPath,
  type SessionLifecycleStatus,
} from '@tpi/contracts';
import type { SessionApiPort, SessionApiResult, SessionCredentials } from '@tpi/core';

export interface HttpSessionApiDeps {
  /** API Gateway base URL without a trailing slash (typed config). */
  readonly baseUrl: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
  /**
   * Explicit opt-in of the deadline-upload capability: the runtime can save, lock and seal the
   * workspace at the academic cutoff. Default off, because not every runtime meets the save/lock
   * contract and an attempt without a capable paired Desktop must never be offered the window.
   */
  readonly supportsDeadlineUpload?: boolean;
}

/** Longest body read: a hostile or broken server must not make the app buffer megabytes. */
const MAX_BODY_BYTES = 64 * 1024;

/** `Retry-After` as seconds: either an integer or an HTTP date (RFC 9110). */
export function parseRetryAfter(value: string | null, nowMs: number): number | undefined {
  if (value === null) {
    return undefined;
  }
  const trimmed = value.trim();
  if (/^\d+$/.test(trimmed)) {
    return Number(trimmed);
  }
  // An HTTP date has month and day names; `Date.parse` alone would read "-5" as a year.
  const date = /[A-Za-z]{3}/.test(trimmed) ? Date.parse(trimmed) : Number.NaN;
  return Number.isNaN(date) ? undefined : Math.max(0, Math.ceil((date - nowMs) / 1000));
}

/**
 * `SessionApiPort` over `fetch` (CON-200, CON-201, CON-600): sends the contract and request id
 * headers, uses device-signed bodies for refresh and logout, applies a timeout, validates every
 * success body with the contract schemas and turns every failure into a value branching on the
 * problem+json `type`.
 *
 * Nothing here logs: bodies, tokens and codes never reach a log (DSK-011).
 */
export function createHttpSessionApi(deps: HttpSessionApiDeps): SessionApiPort {
  const call = createSessionCall(deps);
  const advertisesDeadlineUpload = deps.supportsDeadlineUpload === true;

  return {
    exchange: (request) =>
      call(
        exchangePath(),
        {
          body: exchangeRequestToWire(
            advertisesDeadlineUpload ? { ...request, supportsDeadlineUpload: true } : request,
          ),
        },
        (body) => bySchema(exchangeResponseSchema)(exchangeResponseFromWire(body)),
      ),
    refresh: (credentials, request) =>
      call(refreshPath(credentials.sessionId), { body: refreshRequestToWire(request) }, (body) =>
        bySchema(refreshResponseSchema)(refreshResponseFromWire(body)),
      ),
    // The backend implements the route (204 No Content on success); any 2xx counts as notified.
    logout: (sessionId, request) =>
      call(logoutPath(sessionId), { body: refreshRequestToWire(request) }, () => null),
  };
}

/**
 * The session-token lifecycle routes of the activation contract (revision 1). They use the
 * assessment session token, not a person session: the heartbeat keeps an app-first session connected
 * while the repository is being prepared, and the status read reports activation, deadline and
 * technical abort (readable after revocation so the desktop can tell the truth). The readiness
 * signal says the app finished preparing (images and workspace) and is ready to clone, so the
 * backend can start the clock right before the clone instead of during the image download.
 */
export interface SessionLifecycleApi {
  heartbeat(credentials: SessionCredentials): Promise<SessionApiResult<null>>;
  status(credentials: SessionCredentials): Promise<SessionApiResult<SessionLifecycleStatus>>;
  ready(credentials: SessionCredentials): Promise<SessionApiResult<null>>;
}

/** One call of the public session routes: what every adapter of those routes shares. */
export type SessionCall = <T>(
  path: string,
  init: {
    readonly body?: unknown;
    readonly token?: string;
    readonly method?: 'GET' | 'POST';
  },
  parse: (body: unknown) => T | undefined,
) => Promise<SessionApiResult<T>>;

/** Parses a success body with a zod schema; `undefined` (an invalid response) when it does not fit. */
export const bySchema =
  <T>(schema: { safeParse(input: unknown): { success: true; data: T } | { success: false } }) =>
  (body: unknown): T | undefined => {
    const parsed = schema.safeParse(body);
    return parsed.success ? parsed.data : undefined;
  };

/**
 * Shared fetch plumbing: contract and request id headers, an assessment token only when a private
 * caller supplies it, signed bodies where required, a timeout, no redirects, and every failure as a value.
 */
export function createSessionCall(deps: HttpSessionApiDeps): SessionCall {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? 10_000;
  const newRequestId = deps.newRequestId ?? randomUUID;

  async function call<T>(
    path: string,
    init: {
      readonly body?: unknown;
      readonly token?: string;
      readonly method?: 'GET' | 'POST';
    },
    parse: (body: unknown) => T | undefined,
  ): Promise<SessionApiResult<T>> {
    let response: Response;
    try {
      response = await doFetch(`${deps.baseUrl}${path}`, {
        method: init.method ?? 'POST',
        headers: {
          Accept: 'application/json',
          ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
          [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
          [REQUEST_ID_HEADER]: newRequestId(),
          ...(init.token === undefined ? {} : { Authorization: 'Bearer ' + init.token }),
        },
        ...(init.body === undefined ? {} : { body: JSON.stringify(init.body) }),
        signal: AbortSignal.timeout(timeoutMs),
        // The session API never redirects; following one could send the token elsewhere.
        redirect: 'error',
      });
    } catch (error) {
      return {
        ok: false,
        error: {
          kind: 'network',
          timedOut: error instanceof Error && error.name === 'TimeoutError',
        },
      };
    }

    const serverDateMs = parseServerDate(response.headers.get('Date'));
    const withDate = serverDateMs === undefined ? {} : { serverDateMs };
    const body = await readJson(response);

    if (response.ok) {
      const value = parse(body);
      return value === undefined
        ? { ok: false, error: { kind: 'invalid-response' }, ...withDate }
        : { ok: true, value, ...withDate };
    }

    const slug = problemSlugOf(body);
    const retryAfterSec = parseRetryAfter(response.headers.get('Retry-After'), Date.now());
    const revocationReason = slug === 'session-revoked' ? revocationReasonOf(body) : undefined;
    return {
      ok: false,
      error: {
        kind: 'problem',
        status: response.status,
        ...(slug === undefined ? {} : { slug }),
        ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
        ...(revocationReason === undefined ? {} : { revocationReason }),
      },
      ...withDate,
    };
  }

  return call;
}

export function createHttpSessionLifecycle(deps: HttpSessionApiDeps): SessionLifecycleApi {
  const call = createSessionCall(deps);
  return {
    heartbeat: (credentials) =>
      call(
        sessionHeartbeatPath(credentials.sessionId),
        { method: 'POST', token: credentials.token },
        () => null,
      ),
    status: (credentials) =>
      call(
        sessionLifecycleStatusPath(credentials.sessionId),
        { method: 'GET', token: credentials.token },
        (body) => bySchema(sessionLifecycleStatusSchema)(sessionLifecycleStatusFromWire(body)),
      ),
    // `204 No Content` on success, idempotent: repeating it on every activation wait is harmless.
    ready: (credentials) =>
      call(
        sessionReadyPath(credentials.sessionId),
        { method: 'POST', token: credentials.token },
        () => null,
      ),
  };
}

function parseServerDate(header: string | null): number | undefined {
  if (header === null) {
    return undefined;
  }
  const ms = Date.parse(header);
  return Number.isNaN(ms) ? undefined : ms;
}

/**
 * Reads the body as JSON without ever holding more than `MAX_BODY_BYTES`: a larger declared
 * `Content-Length` is refused before reading, and the stream is cancelled the moment the bytes
 * received cross the cap. Anything unreadable or too large is `undefined`.
 */
export async function readJson(response: Response): Promise<unknown> {
  try {
    const declared = response.headers.get('Content-Length');
    if (declared !== null && Number(declared) > MAX_BODY_BYTES) {
      await response.body?.cancel();
      return undefined;
    }
    const reader = response.body?.getReader();
    if (reader === undefined) {
      return undefined;
    }
    const chunks: Uint8Array[] = [];
    let size = 0;
    for (;;) {
      const { done, value } = await reader.read();
      if (done) {
        break;
      }
      size += value.byteLength;
      if (size > MAX_BODY_BYTES) {
        await reader.cancel();
        return undefined;
      }
      chunks.push(value);
    }
    const text = Buffer.concat(chunks).toString('utf8');
    return text === '' ? undefined : (JSON.parse(text) as unknown);
  } catch {
    return undefined;
  }
}
