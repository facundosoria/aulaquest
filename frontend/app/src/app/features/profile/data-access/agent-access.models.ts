/** Scopes a professor can grant to an agent token. */
export type AgentScope = 'agent.read' | 'agent.draft' | 'agent.rubric.write';

/** Where a token stands, as users-service computes it. */
export type AgentTokenStatus = 'ACTIVE' | 'EXPIRED' | 'REVOKED';

/**
 * A token as the list returns it. The secret and its hash never come back: `tokenHint` is the
 * last characters, enough to tell two tokens apart.
 */
export interface AgentToken {
  readonly id: string;
  readonly clientId: string;
  readonly name: string;
  readonly scopes: readonly AgentScope[];
  readonly tokenHint: string;
  readonly createdAt: string;
  readonly lastUsedAt: string | null;
  readonly expiresAt: string;
  readonly revokedAt: string | null;
  readonly status: AgentTokenStatus;
}

/** The body of the creation. The password (and the code, when the account has TOTP) is the step-up. */
export interface CreateAgentTokenRequest {
  readonly name: string;
  readonly clientId: string;
  readonly scopes: readonly AgentScope[];
  readonly expiresInDays: number;
  readonly currentPassword: string;
  /** Code of the authenticator app or a recovery code; only sent when the account has TOTP. */
  readonly code?: string;
}

/**
 * The answer of the creation. `token` is the secret and exists only in this answer: show it once
 * and drop it. Never keep it in a store, in storage or in a log.
 */
export interface CreatedAgentToken {
  readonly id: string;
  readonly token: string;
  readonly clientId: string;
  readonly name: string;
  readonly scopes: readonly AgentScope[];
  readonly createdAt: string;
  readonly expiresAt: string;
}

/** Scopes the form offers. `agent.rubric.write` is switched off in users-service, so it is not offered. */
export const OFFERED_AGENT_SCOPES: readonly AgentScope[] = ['agent.read', 'agent.draft'];

/** Bounds of the lifetime, as users-service validates them (1..90 days, 30 by default). */
export const AGENT_TOKEN_DAYS = { min: 1, max: 90, default: 30 } as const;

/** Format users-service accepts for the client id. */
export const AGENT_CLIENT_ID_FORMAT = /^[a-z0-9][a-z0-9._-]{0,63}$/;

/** The name is at most this long. */
export const AGENT_TOKEN_NAME_MAX = 100;
