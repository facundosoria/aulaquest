export interface ConnectivityResult {
  readonly reachable: boolean;
  /** Short, human-readable cause when `reachable` is false (for example `HTTP 502` or `timeout`). */
  readonly detail?: string;
}

/**
 * Reachability of the backend through the API Gateway.
 *
 * Serves: DSK-002 (requirement checks). Never rejects for an unreachable backend.
 */
export interface BackendConnectivityPort {
  check(): Promise<ConnectivityResult>;
}
