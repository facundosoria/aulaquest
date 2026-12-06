/**
 * Bulk grade recalculation of one challenge row (`GradingRecalculationController`). The wire is snake_case; the
 * case converter turns it into the camelCase shapes below, so these types never see snake_case keys.
 */

/** RUNNING while the recalculation works, COMPLETED once every attempt has an outcome. */
export type RecalculationStatus = 'RUNNING' | 'COMPLETED';

/** What happened to one attempt. RESOLVED is a CONFLICT the teacher decided. */
export type OutcomeStatus = 'APPLIED' | 'UNCHANGED' | 'CONFLICT' | 'SKIPPED' | 'RESOLVED';

/** Why an attempt was skipped. Kept as text: the front shows a plain sentence for each known value. */
export type SkipReason = 'NO_ORIGINAL_RUN' | 'NOT_CALCULABLE' | 'BASE_NOT_ANNOUNCED';

/** The teacher's decision for a conflict. */
export type ResolutionKind = 'KEEP_MANUAL' | 'TAKE_RECALCULATED';

/**
 * One reason why an original plan version cannot recalculate its attempts. `itemId` is null when the reason is about
 * the whole plan. `code` is the backend's stable name; unknown codes are shown with a generic sentence.
 */
export interface RecalculationProblem {
  readonly itemId: string | null;
  readonly code: string;
  readonly message: string;
}

/** Attempts graded with one original version, and why that version cannot recalculate them. */
export interface PinnedVersion {
  readonly planVersionId: string;
  readonly attemptCount: number;
  /** Empty when this original version can be recalculated with the active one. */
  readonly problems: readonly RecalculationProblem[];
}

/** `GET .../grading-recalculations/preview`: what a recalculation would do. Changes nothing. */
export interface RecalculationPreview {
  readonly challengeId: string;
  readonly planVersionId: string;
  readonly affectedCount: number;
  /** False when some original version cannot be recalculated; the recalculation is then refused as a whole. */
  readonly compatible: boolean;
  readonly pinnedVersions: readonly PinnedVersion[];
}

/** Outcome of one attempt. Grades are null when they do not apply (a skipped attempt has no new grade). */
export interface RecalculationOutcome {
  readonly attemptId: string;
  readonly status: OutcomeStatus;
  readonly skipReason: SkipReason | null;
  /** Newest revision when the attempt was processed; 0 when it had no adjustment. */
  readonly baseRevision: number | null;
  readonly previousQuality: number | null;
  readonly newQuality: number | null;
  readonly resolution: ResolutionKind | null;
  readonly resolvedBy: string | null;
  readonly resolvedAt: string | null;
}

/** A recalculation and its outcomes (`POST` answers it with 201, `GET` reads it again). */
export interface GradingRecalculation {
  readonly id: string;
  readonly challengeId: string;
  readonly planVersionId: string;
  readonly requestedBy: string;
  readonly reason: string;
  readonly status: RecalculationStatus;
  readonly affectedCount: number;
  readonly appliedCount: number;
  readonly unchangedCount: number;
  readonly conflictCount: number;
  readonly skippedCount: number;
  readonly createdAt: string;
  readonly finishedAt: string | null;
  readonly items: readonly RecalculationOutcome[];
}

/** Body of `POST .../grading-recalculations` (sent as `plan_version_id` and `reason`). */
export interface CreateRecalculationRequest {
  readonly planVersionId: string;
  readonly reason: string;
}

/** Body of `POST .../items/{attempt_id}/resolution`. */
export interface ResolveRecalculationRequest {
  readonly resolution: ResolutionKind;
}
