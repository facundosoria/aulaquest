import type { ComponentReadiness } from '@tpi/contracts';

/**
 * Asks a running server component whether it is ready, through its published loopback port. One
 * attempt per call: the Runner owns the retries and the deadline (`readiness.timeoutSec`).
 */
export interface ReadinessProbePort {
  /**
   * `true` when the port answers as `readiness` says (a TCP connect, or an HTTP GET answered 2xx on
   * `readiness.path`). Never rejects: an unreachable port is simply not ready yet.
   */
  check(hostPort: number, readiness: ComponentReadiness): Promise<boolean>;
}
