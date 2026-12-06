import { CorrectionAnswer, CorrectionSuggestion } from './manual-correction.models';

/** An anonymous answer that already has a grade; keeps the order of the service. */
export interface SettledCorrectionAnswer extends CorrectionAnswer {
  readonly questionId: number;
  readonly questionNumber?: number;
  readonly questionType: 'OPEN_ANSWER' | 'SHORT_ANSWER';
  readonly currentScore: number;
  readonly gradedBy: 'TEACHER' | 'AI' | 'AUTO';
  readonly suggestion: CorrectionSuggestion | null;
}

/** A version of the quiz of a challenge with attempts in the course, newest first. */
export interface SettledVersion {
  readonly contentId: string;
  readonly versionNumber: number;
  readonly attempts: number;
}

// The suggestion is the same one the correction queue shows (HU91, HU123): a single type.
export type { CorrectionSuggestion };

/** How the grade is assigned in a bulk rectification. */
export type BulkRectifyMode = 'FULL_SCORE' | 'ZERO' | 'POINTS';

/** Outcome of each answer processed in a bulk rectification. */
export type BulkRectifyItemStatus = 'UPDATED' | 'UNCHANGED' | 'FAILED';

/** Error codes of the answers that failed in a bulk rectification. */
export type BulkRectifyItemError =
  | 'EXPIRED'
  | 'NOT_FOUND'
  | 'INVALID_POINTS'
  | 'RECALCULATION_PENDING'
  | 'THEORY_CORRECTION_STATE_CONFLICT'
  | 'THEORY_CORRECTION_INVALID_REQUEST';

/** Result the back returns for each answer. */
export interface BulkRectifyItemResult {
  readonly correctionId: string;
  readonly status: BulkRectifyItemStatus;
  readonly pointsObtained: number | null;
  readonly error: BulkRectifyItemError | null;
}

/** Body sent to `POST /theoretical-challenge/corrections/bulk`. */
export interface BulkRectifyRequest {
  readonly contentId: string;
  readonly questionId: number;
  readonly correctionIds: readonly string[];
  readonly mode: BulkRectifyMode;
  readonly points: number | null;
  readonly reason: string;
}

/** The 200 response (partial or total) of the bulk rectification endpoint. */
export interface BulkRectifyResponse {
  readonly total: number;
  readonly updated: number;
  readonly unchanged: number;
  readonly failed: number;
  readonly results: readonly BulkRectifyItemResult[];
}

/** Impact computed locally before the bulk rectification is confirmed. */
export interface BulkImpactSummary {
  readonly willChangeCount: number;
  readonly unchangedCount: number;
  readonly deltaPointsFormatted: string;
  readonly deltaCents: number;
}
