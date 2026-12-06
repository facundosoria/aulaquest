import type { ServerResponse } from 'node:http';

const REASONS: Readonly<Record<number, string>> = {
  400: 'Bad Request',
  401: 'Unauthorized',
  403: 'Forbidden',
  404: 'Not Found',
  405: 'Method Not Allowed',
  409: 'Conflict',
  413: 'Payload Too Large',
  422: 'Unprocessable Entity',
  426: 'Upgrade Required',
  429: 'Too Many Requests',
  501: 'Not Implemented',
  503: 'Service Unavailable',
};

/**
 * Error with the CON-600 shape (`application/problem+json`: timestamp, status, error, message, type,
 * detail), as produced by the repo's `ProblemResponses`. Messages never echo what the client sent.
 */
export class Problem extends Error {
  readonly status: number;
  readonly slug: string;
  readonly retryAfterSec: number | undefined;
  /** Extension members of the body, snake_case as on the wire (e.g. `revocation_reason`). */
  readonly extensions: Readonly<Record<string, unknown>>;

  constructor(
    status: number,
    slug: string,
    message: string,
    retryAfterSec?: number,
    extensions: Readonly<Record<string, unknown>> = {},
  ) {
    super(message);
    this.name = 'Problem';
    this.status = status;
    this.slug = slug;
    this.retryAfterSec = retryAfterSec;
    this.extensions = extensions;
  }
}

export const TYPE_PREFIX = 'https://tpi.utn.frc/errors/';

export function problemBody(problem: Problem, nowMs: number): Record<string, unknown> {
  return {
    timestamp: new Date(nowMs).toISOString(),
    status: problem.status,
    error: REASONS[problem.status] ?? 'Error',
    message: problem.message,
    type: `${TYPE_PREFIX}${problem.slug}`,
    detail: problem.message,
    // Like the backend (contracts 1.2-draft): the wait of a rate limit also travels in the body.
    ...(problem.slug === 'rate-limited' && problem.retryAfterSec !== undefined
      ? { retry_after_seconds: problem.retryAfterSec }
      : {}),
    ...problem.extensions,
  };
}

export function writeProblem(
  res: ServerResponse,
  problem: Problem,
  nowMs: number,
  headers: Record<string, string> = {},
): void {
  const payload = JSON.stringify(problemBody(problem, nowMs));
  res.writeHead(problem.status, {
    'Content-Type': 'application/problem+json',
    'Content-Length': Buffer.byteLength(payload),
    'Cache-Control': 'no-store',
    ...(problem.retryAfterSec === undefined
      ? {}
      : { 'Retry-After': String(problem.retryAfterSec) }),
    ...headers,
  });
  res.end(payload);
}
