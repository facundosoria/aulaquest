/**
 * Domain models for the professor authoring copilot of a practical challenge.
 *
 * The `tpi-practical-challenge` service answers the bare authoring DTOs without
 * the standard `ApiResponse` envelope. Wire keys are snake_case and the shared
 * case-converter interceptor maps them to the camelCase names used here.
 */

/** Lifecycle of one durable authoring operation. */
export type PracticalAuthoringOperationStatus =
  'PENDING_DISPATCH' | 'ACCEPTED' | 'GENERATING' | 'READY' | 'FAILED' | 'EXPIRED' | 'CANCELLED';

/** States that are still being dispatched or generated and are polled. */
export const PRACTICAL_AUTHORING_ACTIVE_OPERATION_STATUSES = [
  'PENDING_DISPATCH',
  'ACCEPTED',
  'GENERATING',
] as const satisfies readonly PracticalAuthoringOperationStatus[];

/** Lifecycle of the reviewable proposal produced by an operation. */
export type PracticalAuthoringProposalStatus =
  'PENDING_REVIEW' | 'ACCEPTED' | 'REJECTED' | 'STALE' | 'EXPIRED';

/** Kind of file change proposed for one repository path. */
export type PracticalAuthoringChangeKind = 'CREATE' | 'MODIFY' | 'DELETE';

/**
 * State of an authoring operation returned by the create, replay and poll
 * endpoints. It never carries the snapshot, the instruction or provider data.
 */
export interface PracticalAuthoringOperation {
  readonly operationId: string;
  readonly challengeId: string;
  readonly status: PracticalAuthoringOperationStatus;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  readonly proposalId: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly expiresAt: string;
  readonly errorCode: string | null;
}

/**
 * One complete file change of a proposal. `afterContent` is the whole final
 * content, never a patch; `CREATE` has a null `beforeSha256` and `DELETE` has a
 * null `afterContent`.
 */
export interface PracticalAuthoringChange {
  readonly operation: PracticalAuthoringChangeKind;
  readonly path: string;
  readonly beforeSha256: string | null;
  readonly afterContent: string | null;
}

/**
 * Reviewable document produced by an operation. Accepting it never writes Git:
 * the front applies the accepted contents to its local draft and the existing
 * template save remains the only Git write.
 */
export interface PracticalAuthoringProposal {
  readonly proposalId: string;
  readonly operationId: string;
  readonly challengeId: string;
  readonly status: PracticalAuthoringProposalStatus;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  readonly summary: string;
  readonly operations: readonly PracticalAuthoringChange[];
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly expiresAt: string;
  readonly decidedAt: string | null;
}

/** One file of the complete editor draft sent to generate a proposal. */
export interface PracticalAuthoringDraftFile {
  readonly path: string;
  readonly content: string;
}

/** Body of `POST /authoring/operations`. */
export interface PracticalAuthoringStartRequest {
  readonly instruction: string;
  readonly baseRevision: string;
  /** Complete editor draft; omitted keeps the legacy saved-template snapshot. */
  readonly draftFiles?: readonly PracticalAuthoringDraftFile[];
}

/** Professor decision supported by the proposal decision endpoint. */
export type PracticalAuthoringDecision = 'ACCEPT' | 'REJECT';

/** Body of `POST /authoring/proposals/{proposal_id}/decision`. */
export interface PracticalAuthoringDecisionRequest {
  readonly decision: PracticalAuthoringDecision;
  readonly acceptedPaths: readonly string[];
}

/** Stable, safe error codes published by the authoring endpoints. */
export const PRACTICAL_AUTHORING_ERROR_CODES = [
  'invalid_authoring_request',
  'authoring_operation_active',
  'authoring_proposal_pending',
  'authoring_operation_expired',
  'authoring_proposal_expired',
  'stale_authoring_proposal',
  'invalid_authoring_change_set',
  'authoring_base_revision_unavailable',
  'idempotency_key_reused',
  'authoring_operation_not_found',
  'authoring_proposal_not_found',
  'authoring_proposal_decided',
  'course_authoring_policy_unavailable',
  'authoring_provider_unavailable',
] as const;

/** Stable, safe error code published by the authoring endpoints. */
export type PracticalAuthoringErrorCode = (typeof PRACTICAL_AUTHORING_ERROR_CODES)[number];

/**
 * Tells whether an operation is still active, so it is the only kind that is
 * polled and counted against the backend limits.
 * @param status operation status
 * @returns true for PENDING_DISPATCH, ACCEPTED and GENERATING
 */
export function isPracticalAuthoringOperationActive(
  status: PracticalAuthoringOperationStatus,
): boolean {
  return (PRACTICAL_AUTHORING_ACTIVE_OPERATION_STATUSES as readonly string[]).includes(status);
}

/**
 * Tells whether an operation reached a terminal state, so polling must stop.
 * @param status operation status
 * @returns true for READY, FAILED, EXPIRED and CANCELLED
 */
export function isPracticalAuthoringOperationTerminal(
  status: PracticalAuthoringOperationStatus,
): boolean {
  return !isPracticalAuthoringOperationActive(status);
}
