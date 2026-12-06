/**
 * Wire types of the calibration drafts, limits, verifications and reactivation of llm-service
 * (OpenAPI 3.21.0). Like the rest of `calibration.models.ts`, they keep the backend's snake_case.
 */

/** Longest reason llm-service keeps for a verification or a reactivation. */
export const REASON_MAX_LENGTH = 500;

export type DraftState = 'DRAFT' | 'CONSUMED' | 'ABANDONED';

/** `POST/GET/PATCH /courses/{courseId}/calibration-drafts[/{draftId}]`. */
export interface CalibrationDraft {
  draft_id: string;
  course_id: string;
  challenge_id?: string | null;
  target_type: 'COURSE' | 'CHALLENGE';
  revision: number;
  state: DraftState;
  /** A JSON object sent and kept as text (see `DRAFT_BASELINE`). */
  baseline: string;
  created_at: string;
  updated_at: string;
}

/** The resources a draft calibrates with; every field is optional while it is a draft. */
export interface DraftSelection {
  rubric_version_id?: string | null;
  golden_set_version_id?: string | null;
  challenge_id?: string | null;
  skill_version_ids?: string[];
}

/**
 * The draft baseline. llm-service reads it as text that must hold a JSON object (the controller
 * takes a string, although the OpenAPI shows an object); the course wizard has nothing more to
 * say about where the draft starts from, so it sends an empty object.
 */
export const DRAFT_BASELINE = '{}';

/** `GET /courses/{courseId}/calibration-limits`: the institutional caps of a calibration. */
export interface CalibrationLimits {
  policy_id: string;
  effective_from: string;
  effective_to?: string | null;
  max_skill_count?: number;
  max_skill_bytes?: number;
  max_context_tokens?: number;
  max_requests_per_window?: number;
  window_seconds?: number;
}

/** `PUT /admin/calibration-limits` body. */
export interface CalibrationLimitsUpdate {
  limits: {
    max_skill_count: number;
    max_skill_bytes: number;
    max_context_tokens: number;
    max_requests_per_window: number;
    window_seconds: number;
  };
  effective_from: string;
}

export type VerificationState =
  'QUEUED' | 'RUNNING' | 'PASSED' | 'FAILED_TOLERANCE' | 'FAILED_OPERATIONAL' | 'CANCELLED';

/** `POST /courses/{courseId}/calibration-verifications` (202) and the detail `GET`. */
export interface CalibrationVerification {
  verification_id: string;
  course_cohort_id: string;
  activation_id: string;
  origin: 'SCHEDULED' | 'MANUAL';
  reason?: string | null;
  state: VerificationState;
  requested_at: string;
  started_at?: string | null;
  finished_at?: string | null;
  last_error_code?: string | null;
  calibration_validity?: string | null;
  evaluator_availability?: string | null;
  safe_reason_code?: string | null;
}

/** @param state a verification state @returns whether it will not change any more */
export function isFinalVerification(state: VerificationState): boolean {
  return state !== 'QUEUED' && state !== 'RUNNING';
}

/**
 * Stable codes of the verification and reactivation endpoints that the screens explain; anything
 * else reads as a generic failure.
 */
export const VERIFICATION_ERROR_CODES = [
  'VERIFICATION_ALREADY_OPEN',
  'CALIBRATION_ACTIVATION_NOT_ACTIVE',
  'CALIBRATED_PROVIDER_UNAVAILABLE',
  'CALIBRATION_VERIFICATION_PENDING',
  'HISTORICAL_CALIBRATION_NOT_REACTIVATABLE',
  'REACTIVATION_PRECONDITION_FAILED',
  'CALIBRATION_ACTIVATION_CONFLICT',
] as const;
export type VerificationErrorCode = (typeof VERIFICATION_ERROR_CODES)[number];
