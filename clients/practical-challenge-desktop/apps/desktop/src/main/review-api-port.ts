import {
  refusedApiResponse,
  type ApiDiscovery,
  type ApiResponse,
  type ApiStatus,
} from '../shared/api';
import { buildUrl, validateRequest } from './api-request-policy';
import { httpRequest } from './api-http';
import { discoverEndpoints } from './openapi-discovery';

/** The Postman-style API tab of the review code window, wired to the review's own backend. */
export interface ReviewApiPort {
  status(): ApiStatus;
  endpoints(): Promise<ApiDiscovery>;
  send(request: unknown): Promise<ApiResponse>;
  cancel(): void;
  choose(id: unknown): Promise<void>;
  select(id: unknown): Promise<void>;
}

const DISCOVERY_PATHS = ['/v3/api-docs', '/openapi.json', '/swagger/v1/swagger.json'];

/**
 * The reviewed backend runs in its own container with its host port published on loopback. The
 * token never reaches this file: the review already authorized the teacher, and these requests are
 * read-only calls the teacher writes by hand.
 */
export function createReviewApiPort(origin: string): ReviewApiPort {
  const base = new URL(origin);
  let inFlight: AbortController | undefined;

  const status = (): ApiStatus => ({
    state: 'ready',
    available: true,
    targets: [
      {
        id: 'api',
        name: 'api',
        role: 'backend',
        state: 'ready',
        selectable: true,
        port: base.port === '' ? 80 : Number(base.port),
      },
    ],
    selected: 'api',
    scope: 'review',
  });

  const endpoints = async (): Promise<ApiDiscovery> =>
    discoverEndpoints(
      async (path) => {
        const response = await httpRequest(`${base.origin}${path}`, {
          method: 'GET',
          headers: [],
          body: null,
        });
        return response.status >= 200 && response.status < 300 ? response.body : undefined;
      },
      [],
      DISCOVERY_PATHS,
    );

  const send = async (raw: unknown): Promise<ApiResponse> => {
    const validated = validateRequest(raw);
    if (!validated.ok) return refusedApiResponse(validated.error);
    let url: string;
    try {
      url = buildUrl(base.origin, validated.request);
    } catch {
      return refusedApiResponse('invalid-request');
    }
    inFlight?.abort();
    const abort = new AbortController();
    inFlight = abort;
    const started = performance.now();
    try {
      const response = await httpRequest(url, {
        method: validated.request.method,
        headers: validated.request.headers,
        body: validated.request.body === '' ? null : validated.request.body,
        signal: abort.signal,
      });
      return {
        ok: response.status >= 200 && response.status < 300,
        status: response.status,
        statusText: response.statusText,
        elapsedMs: Math.round(performance.now() - started),
        headers: response.headers,
        body: response.body,
        truncated: response.truncated,
      };
    } catch {
      return refusedApiResponse(abort.signal.aborted ? 'cancelled' : 'transport');
    } finally {
      if (inFlight === abort) inFlight = undefined;
    }
  };

  return {
    status,
    endpoints,
    send,
    cancel: () => {
      inFlight?.abort();
      inFlight = undefined;
    },
    choose: () => Promise.resolve(),
    select: () => Promise.resolve(),
  };
}
