import { HttpErrorResponse } from '@angular/common/http';

import { environment } from '../../../environments/environment';
import { ApiError } from '../models/problem-details.model';

/** The request a failure belongs to. Only its method and path are ever printed. */
export interface HttpErrorRequest {
  method: string;
  url: string;
}

export interface DescribeHttpErrorOptions {
  request?: HttpErrorRequest;
  /** Defaults to `environment.production`. */
  production?: boolean;
}

/** The failures `authInterceptor` and `HttpClient` surface. */
export type HttpFailure = ApiError | HttpErrorResponse;

interface HttpFailureFacts {
  status: number | null;
  code: string | null;
  requestId: string | null;
  path: string | null;
  params: Record<string, unknown>;
}

const MAX_CAUSE_DEPTH = 5;

/** Finds the HTTP failure behind an error, unwrapping `cause` like `httpResource` errors do. */
export function asHttpFailure(error: unknown): HttpFailure | null {
  let current: unknown = error;
  for (let depth = 0; depth < MAX_CAUSE_DEPTH; depth++) {
    if (current instanceof ApiError || current instanceof HttpErrorResponse) {
      return current;
    }
    if (!(current instanceof Error) || !current.cause) {
      return null;
    }
    current = current.cause;
  }
  return null;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function stringOrNull(value: unknown): string | null {
  return typeof value === 'string' && value !== '' ? value : null;
}

/** Drops the origin, the query string and the fragment: they may carry ids or tokens. */
function pathOf(url: string): string {
  return url.replace(/^[a-z][a-z\d+.-]*:\/\/[^/]+/i, '').split(/[?#]/)[0];
}

function factsOf(failure: HttpFailure): HttpFailureFacts {
  if (failure instanceof ApiError) {
    return {
      status: failure.problem.status,
      code: failure.code,
      requestId: stringOrNull(failure.problem.requestId),
      path: stringOrNull(failure.problem.instance),
      params: { ...failure.params },
    };
  }
  const body = isRecord(failure.error) ? failure.error : {};
  return {
    status: failure.status,
    code: stringOrNull(body['code']),
    requestId: stringOrNull(body['requestId']) ?? stringOrNull(body['request_id']),
    path: stringOrNull(failure.url),
    params: isRecord(body['params']) ? body['params'] : {},
  };
}

/**
 * The only thing allowed to reach the console about a failed request.
 *
 * Development: `METHOD /path status CODE`. Production: `code=... request_id=...`, enough for
 * support to find the request in the backend logs, and nothing else (no path, detail, params
 * or instance). The full response stays in the Network tab.
 */
export function describeHttpError(error: unknown, options: DescribeHttpErrorOptions = {}): string {
  const failure = asHttpFailure(error);
  const production = options.production ?? environment.production;

  if (!failure) {
    return error instanceof Error ? error.name : 'Unknown error';
  }

  const facts = factsOf(failure);

  if (production) {
    const identifiers = [
      facts.code && `code=${facts.code}`,
      facts.requestId && `request_id=${facts.requestId}`,
    ].filter(Boolean);
    return identifiers.length > 0 ? identifiers.join(' ') : `status=${facts.status ?? 'unknown'}`;
  }

  const path = options.request ? pathOf(options.request.url) : facts.path && pathOf(facts.path);
  return [options.request?.method, path, facts.status === 0 ? 'NETWORK' : facts.status, facts.code]
    .filter(part => part !== null && part !== undefined && part !== '')
    .join(' ');
}

/** The contract `params` of a failure (e.g. `retryAfterSeconds`), for debug-level logging only. */
export function httpErrorParams(error: unknown): Record<string, unknown> | null {
  const failure = asHttpFailure(error);
  if (!failure) return null;
  const { params } = factsOf(failure);
  return Object.keys(params).length > 0 ? params : null;
}
