/**
 * Copy of a Motor challenge into a course cohort (F-06 of the cohort-content work).
 *
 * The Motor exposes the operation asynchronously: the `POST` answers with the operation and, when
 * it is still `PENDING`, the UI polls `GET .../copy-operations/{operationId}` until `COMPLETED` or
 * `FAILED`. A replay of a copy that already happened answers `200` with the same operation, so the
 * screen treats it as a success instead of copying the challenge twice.
 */
export type ChallengeCopyStatus = 'PENDING' | 'COMPLETED' | 'FAILED';

/** One copy operation, as both endpoints answer it (already camelCase after the interceptor). */
export interface ChallengeCopyOperation {
  operationId: string;
  status: ChallengeCopyStatus;
  /** Challenge the copy is, once `COMPLETED`; null while pending or failed. */
  destinationId: string | null;
  sourceChallengeId: string;
  sourceVersion: number | null;
  /** Why the copy failed, when it did; null otherwise. */
  error: string | null;
  destinationCourseCohortId: string;
}

/** Body of `POST {private-path}/challenges/{challengeId}/copy-to-cohort`. */
export interface ChallengeCopyRequest {
  destinationCourseCohortId: string;
}
