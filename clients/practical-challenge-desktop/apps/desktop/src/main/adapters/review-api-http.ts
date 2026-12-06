import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  REQUEST_ID_HEADER,
  parseReviewExchange,
  problemSlugOf,
  reviewExchangePath,
} from '@tpi/contracts';
import type { ReviewExchangePort } from '../review-controller';
import { parseRetryAfter, readJson } from './session-api-http';

export interface HttpReviewExchangeDeps {
  /** Base of the API gateway without a trailing slash (typed configuration). */
  readonly baseUrl: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
}

/**
 * The backend announces the archive as a path of THIS gateway
 * (`/api/practical-challenge/public/review/sessions/{id}/archive`): a host is never written on the
 * wire. The announced path is joined to `baseUrl` on a shallow copy of the body before validation,
 * so the absolute-URL rules of the contract stay exactly as they are.
 *
 * Only a single-slash path is resolved. `//host/...` is protocol-relative and would name another
 * host, so it is left untouched and the contract refuses it; an absolute URL is kept verbatim, but
 * `createHttpReviewExchange` rejects it unless it shares the gateway origin: the archive is
 * downloaded with the review token and that token never leaves the gateway.
 */
export function resolveAnnouncedArchiveUrl(body: unknown, baseUrl: string): unknown {
  if (body === null || typeof body !== 'object') return body;
  const record = body as Record<string, unknown>;
  const reviewPackage = record['review_package'];
  if (reviewPackage === null || typeof reviewPackage !== 'object') return body;
  const archive = (reviewPackage as Record<string, unknown>)['archive'];
  if (archive === null || typeof archive !== 'object') return body;
  const announced = (archive as Record<string, unknown>)['url'];
  if (typeof announced !== 'string') return body;
  if (!announced.startsWith('/') || announced.startsWith('//')) return body;
  const base = baseUrl.replace(/\/+$/, '');
  return {
    ...record,
    review_package: {
      ...(reviewPackage as Record<string, unknown>),
      archive: { ...(archive as Record<string, unknown>), url: `${base}${announced}` },
    },
  };
}

/** The archive URL of a resolved exchange body, or undefined when the shape is not the contract's. */
function announcedArchiveUrlOf(body: unknown): string | undefined {
  if (body === null || typeof body !== 'object') return undefined;
  const reviewPackage = (body as Record<string, unknown>)['review_package'];
  if (reviewPackage === null || typeof reviewPackage !== 'object') return undefined;
  const archive = (reviewPackage as Record<string, unknown>)['archive'];
  if (archive === null || typeof archive !== 'object') return undefined;
  const url = (archive as Record<string, unknown>)['url'];
  return typeof url === 'string' ? url : undefined;
}

/** Whether the archive URL stays on the gateway that issued the token. */
function isGatewayArchiveUrl(archiveUrl: string, baseUrl: string): boolean {
  try {
    const gateway = new URL(baseUrl);
    return new URL(archiveUrl, gateway).origin === gateway.origin;
  } catch {
    return false;
  }
}

/**
 * `ReviewExchangePort` over `fetch`: one bodyless `POST` to the public review exchange (the code is
 * the path, never a payload, a device key or a token), with the contract headers and a request id.
 * It never follows a redirect (the code travels in the path and must not be handed to another
 * origin), resolves the announced archive path against this gateway, refuses an archive on another
 * origin before the review token can be sent to it, validates the answer with the review contract,
 * and answers a value for every failure. It logs nothing: the body carries the review token.
 */
export function createHttpReviewExchange(deps: HttpReviewExchangeDeps): ReviewExchangePort {
  const doFetch = deps.fetch ?? fetch;
  // The first exchange of a submission builds its ZIP by reading Git; on a cold repository
  // that takes longer than the old ten seconds (it took 16.7 s in the deployed environment).
  // Waiting for the token is better than burning a one-time code on a client timeout.
  const timeoutMs = deps.timeoutMs ?? 60_000;
  const newRequestId = deps.newRequestId ?? randomUUID;

  return async (code, ticket) => {
    let response: Response;
    try {
      response = await doFetch(`${deps.baseUrl}${reviewExchangePath(code)}`, {
        method: 'POST',
        headers: {
          Accept: 'application/json',
          [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
          [REQUEST_ID_HEADER]: newRequestId(),
          // The backend only exchanges a code together with the ticket the web signed for it.
          ...(ticket === undefined ? {} : { 'X-Review-Ticket': ticket }),
        },
        signal: AbortSignal.timeout(timeoutMs),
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

    const body = await readJson(response);
    if (!response.ok) {
      const slug = problemSlugOf(body);
      const retryAfterSec = parseRetryAfter(response.headers.get('Retry-After'), Date.now());
      return {
        ok: false,
        error: {
          kind: 'problem',
          status: response.status,
          ...(slug === undefined ? {} : { slug }),
          ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
        },
      };
    }
    const resolved = resolveAnnouncedArchiveUrl(body, deps.baseUrl);
    const archiveUrl = announcedArchiveUrlOf(resolved);
    if (archiveUrl !== undefined && !isGatewayArchiveUrl(archiveUrl, deps.baseUrl)) {
      return { ok: false, error: { kind: 'invalid-response' } };
    }
    const parsed = parseReviewExchange(resolved);
    if (parsed.ok) return parsed;
    return {
      ok: false,
      error:
        parsed.error.reason === 'invalid-response'
          ? { kind: 'invalid-response' }
          : { kind: 'unsupported-stack', message: parsed.error.message },
    };
  };
}
