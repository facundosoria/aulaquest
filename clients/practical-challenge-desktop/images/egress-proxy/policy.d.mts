// Types of the pure policy helpers in `policy.mjs`, which the app imports too (the VM egress relay
// decides with the very same functions as the Docker proxy: one policy, one implementation).

/** A parsed and validated policy file (see `parsePolicy`). */
export interface ProxyPolicy {
  readonly destinations: Map<
    string,
    { readonly ports: Set<number>; readonly allowPrivate: boolean }
  >;
  readonly listenPort: number;
  readonly maxConnectionsPerSource: number;
  readonly idleTimeoutMs: number;
}

export type PolicyDecision =
  | { readonly allowed: true; readonly allowPrivate: boolean }
  | { readonly allowed: false; readonly reason: 'host-not-allowed' | 'port-not-allowed' };

export const MAX_CONNECTIONS: number;
export const MAX_POLICY_DESTINATIONS: number;
export const MAX_PORTS_PER_DESTINATION: number;
export const POLICY_VERSION: number;
export const PRIVATE_EXCEPTION_HOST: string;

export function normalizeHost(host: string): string;
export function parseAuthority(
  authority: string | undefined,
): { host: string; port: number } | undefined;
export function forbiddenAddress(address: string, allowPrivate?: boolean): boolean;
export function parsePolicy(raw: unknown): ProxyPolicy;
export function decideDestination(policy: ProxyPolicy, host: string, port: number): PolicyDecision;
