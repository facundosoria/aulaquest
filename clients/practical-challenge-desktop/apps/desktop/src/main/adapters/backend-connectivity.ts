import type { BackendConnectivityPort } from '@tpi/core';
import { m } from '@tpi/core';

export interface BackendConnectivityDeps {
  /** API Gateway base URL without a trailing slash (typed config). */
  readonly apiGatewayUrl: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
}

export const PING_PATH = '/api/practical-challenge/public/ping';

/** Public ping through the gateway (DSK-002). A failure is a result, never an exception. */
export function createBackendConnectivity(deps: BackendConnectivityDeps): BackendConnectivityPort {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? 5000;

  return {
    async check() {
      try {
        const response = await doFetch(`${deps.apiGatewayUrl}${PING_PATH}`, {
          method: 'GET',
          signal: AbortSignal.timeout(timeoutMs),
        });
        return response.ok
          ? { reachable: true }
          : { reachable: false, detail: `HTTP ${response.status} from ${deps.apiGatewayUrl}` };
      } catch (error) {
        const timedOut = error instanceof Error && error.name === 'TimeoutError';
        return {
          reachable: false,
          detail: timedOut
            ? m('adaptersBackendConnectivity.sin-respuesta-de', {
                apiGatewayUrl: deps.apiGatewayUrl,
                seconds: timeoutMs / 1000,
              })
            : m('adaptersBackendConnectivity.no-se-puede-llegar-a', {
                apiGatewayUrl: deps.apiGatewayUrl,
              }),
        };
      }
    },
  };
}
