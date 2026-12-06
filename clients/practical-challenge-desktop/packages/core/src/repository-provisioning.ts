import { attemptLabels, type Labels } from './labels';
import { ROLE_LABEL_KEY } from './session-resource-cleaner';

/**
 * Runtime half of the repository provisioning port (the types live in
 * `ports/repository-provisioner.ts`): the closed failure taxonomy of the design (section 6.5), the
 * numbers the contract fixes and the labels every adapter puts on what it creates.
 *
 * Serves: DSK-018.
 */

/**
 * The closed taxonomy of section 6.5. Every failure of a provisioning call is exactly one of these
 * (A10); adding one is a contract change, not an adapter decision.
 */
export const PROVISION_FAILURE_REASONS = [
  'network',
  'unavailable',
  'timeout',
  'repo-not-ready',
  /** The backend answered 503 `workspace-provisioning`: the repository is still being created. */
  'workspace-provisioning',
  /** The backend answered 409 `workspace-failed`: the repository could not be created. */
  'workspace-failed',
  'auth-rejected',
  'session-ended',
  'attempt-not-active',
  'access-denied',
  'egress-blocked',
  'workspace-conflict',
  'disk-full',
  'daemon-unavailable',
  /** The Docker daemon refused this user (outside the `docker` or `docker-users` group, DSK-031). */
  'docker-permission',
  'cancelled',
  'internal',
] as const;

export type ProvisionFailureReason = (typeof PROVISION_FAILURE_REASONS)[number];

export function isProvisionFailureReason(value: string): value is ProvisionFailureReason {
  return (PROVISION_FAILURE_REASONS as readonly string[]).includes(value);
}

/** What the student is asked to do (design section 8). `CANCELLED` is the state, not a failure. */
export type ProvisionFailureClass =
  | 'CHECK_CONNECTION'
  | 'RETRY_LATER'
  | 'SESSION_ENDED'
  | 'ATTEMPT_CLOSED'
  | 'ENVIRONMENT_BROKEN'
  | 'WORKSPACE_CONFLICT'
  | 'FREE_DISK'
  | 'START_DOCKER'
  /** The user may not use Docker: only joining the group and signing in again fixes it (DSK-031). */
  | 'DOCKER_PERMISSION'
  /** The backend is still creating the repository and the waiting budget ran out: Retry helps. */
  | 'WORKSPACE_PROVISIONING'
  /** The backend failed to create the repository: only starting again from the web helps. */
  | 'WORKSPACE_FAILED'
  | 'CANCELLED';

export interface ProvisionFailureInfo {
  /**
   * `yes`: the orchestrator retries inside the step (IDE-019). `once`: it first verifies the session
   * and retries a single time with a fresh token. `no`: never retried automatically.
   */
  readonly retry: 'yes' | 'once' | 'no';
  /** Class of the student-facing action; `auth-rejected` becomes `SESSION_ENDED` when the session is lost. */
  readonly failureClass: ProvisionFailureClass;
}

/** Design 6.5: the `Retryable` column and the orchestrator reaction, as data. */
export const PROVISION_FAILURE_INFO: Readonly<
  Record<ProvisionFailureReason, ProvisionFailureInfo>
> = {
  network: { retry: 'yes', failureClass: 'CHECK_CONNECTION' },
  unavailable: { retry: 'yes', failureClass: 'RETRY_LATER' },
  timeout: { retry: 'yes', failureClass: 'RETRY_LATER' },
  'repo-not-ready': { retry: 'yes', failureClass: 'RETRY_LATER' },
  // Retried by the orchestrator with its own time budget, not with the 3-attempt one.
  'workspace-provisioning': { retry: 'yes', failureClass: 'WORKSPACE_PROVISIONING' },
  'workspace-failed': { retry: 'no', failureClass: 'WORKSPACE_FAILED' },
  'auth-rejected': { retry: 'once', failureClass: 'RETRY_LATER' },
  'session-ended': { retry: 'no', failureClass: 'SESSION_ENDED' },
  'attempt-not-active': { retry: 'no', failureClass: 'ATTEMPT_CLOSED' },
  'access-denied': { retry: 'no', failureClass: 'ENVIRONMENT_BROKEN' },
  'egress-blocked': { retry: 'no', failureClass: 'ENVIRONMENT_BROKEN' },
  'workspace-conflict': { retry: 'no', failureClass: 'WORKSPACE_CONFLICT' },
  'disk-full': { retry: 'no', failureClass: 'FREE_DISK' },
  'daemon-unavailable': { retry: 'no', failureClass: 'START_DOCKER' },
  'docker-permission': { retry: 'no', failureClass: 'DOCKER_PERMISSION' },
  cancelled: { retry: 'no', failureClass: 'CANCELLED' },
  internal: { retry: 'no', failureClass: 'ENVIRONMENT_BROKEN' },
};

/** The `failed` arm of `ProvisionOutcome`. Declared here so the builder below needs no port import. */
export interface ProvisionFailure {
  readonly kind: 'failed';
  readonly reason: ProvisionFailureReason;
  /** Always the table's value (`PROVISION_FAILURE_INFO[reason].retry !== 'no'`). */
  readonly retryable: boolean;
  /** Seconds the backend asked to wait; only meaningful for `unavailable` and `workspace-provisioning`. */
  readonly retryAfterSec?: number;
  /** Short sanitized English text for the log; never shown to the student (A10). */
  readonly detail?: string;
}

/** Builds a `failed` outcome with the `retryable` flag the taxonomy fixes for `reason` (A10). */
export function provisionFailure(
  reason: ProvisionFailureReason,
  extra: { readonly retryAfterSec?: number; readonly detail?: string } = {},
): ProvisionFailure {
  return {
    kind: 'failed',
    reason,
    retryable: PROVISION_FAILURE_INFO[reason].retry !== 'no',
    ...(extra.retryAfterSec === undefined ? {} : { retryAfterSec: extra.retryAfterSec }),
    ...(extra.detail === undefined ? {} : { detail: extra.detail }),
  };
}

/**
 * Total time the setup waits for a repository the backend is still creating (`workspace-provisioning`).
 * Independent of the 3-attempt budget of the other retryable reasons.
 *
 * The backend's preparation limit is two minutes; waiting less would give up while the server is
 * still legitimately creating the repository. A client timeout is not a server cancellation or a
 * refund: the same attempt identity stays usable and a manual Retry gets a fresh budget.
 */
export const WORKSPACE_PROVISIONING_BUDGET_MS = 120_000;
/** One wait between two tries of that class never exceeds this, whatever `Retry-After` says. */
export const WORKSPACE_PROVISIONING_MAX_RETRY_AFTER_MS = 10_000;
/** The wait used when the backend sent no usable `Retry-After`. */
export const WORKSPACE_PROVISIONING_DEFAULT_RETRY_AFTER_SEC = 3;
/** Full jitter added on top of the (capped) `Retry-After`. */
export const WORKSPACE_PROVISIONING_JITTER_MS = 1_000;

/** P6: the token handed to a call is valid for at least this long. */
export const PROVISION_MIN_TOKEN_VALIDITY_MS = 600_000;
/** P8: the default bound of one call; `signal` aborts after it. */
export const PROVISION_CALL_TIMEOUT_MS = 15 * 60_000;
/** A6: an aborted call stops, cleans what it created and settles within this time. */
export const PROVISION_ABORT_DEADLINE_MS = 10_000;
/** A9: `onProgress` is called at most this many times per second. */
export const PROVISION_PROGRESS_MAX_PER_SECOND = 4;

/** A5: the `tpi.role` of every resource a provisioner creates. */
export const REPOSITORY_PROVISIONER_ROLE = 'repository-provisioner';

/**
 * A5: `tpi.session`, `tpi.attempt` and `tpi.role=repository-provisioner`. Every container, network
 * or temporary volume an adapter creates carries exactly these (the engine guard already refuses a
 * resource without the session label).
 */
export function repositoryProvisionerLabels(sessionId: string, attemptKey: string): Labels {
  return attemptLabels(sessionId, attemptKey, { [ROLE_LABEL_KEY]: REPOSITORY_PROVISIONER_ROLE });
}
