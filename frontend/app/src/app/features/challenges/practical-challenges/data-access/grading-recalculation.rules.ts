import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';

import {
  OutcomeStatus,
  RecalculationOutcome,
  RecalculationProblem,
  ResolutionKind,
} from './grading-recalculation.models';

/** Backend code of a recalculation refused as a whole (422), with its `problems` when the plan is incompatible. */
export const RECALCULATION_REJECTED_CODE = 'PRACTICAL_GRADING_RECALCULATION_REJECTED';

/** Backend code of a decision that does not apply to the outcome (409): already resolved, or no longer recalculable. */
export const RECALCULATION_CONFLICT_CODE = 'PRACTICAL_GRADING_RECALCULATION_CONFLICT';

/** Backend code of a decision refused because the attempt grade changed after the recalculation (409). */
export const RECALCULATION_ITEM_STALE_CODE = 'PRACTICAL_GRADING_RECALCULATION_ITEM_STALE';

/** Backend code of a recalculation or an attempt outcome that does not exist (404). */
export const RECALCULATION_NOT_FOUND_CODE = 'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND';

/**
 * What a failed recalculation request was about. The page maps each kind to one plain sentence; the backend text is
 * never shown.
 */
export type RecalculationErrorKind =
  'rejected' | 'forbidden' | 'not-found' | 'stale' | 'server' | 'unknown';

/** Known problem codes, each with its own sentence. Any other code gets the generic sentence. */
const PROBLEM_CODES: readonly string[] = [
  'NEW_ITEM',
  'REFERENCE_CHANGED',
  'CONFIGURATION_CHANGED',
  'ADAPTER_POLICY_CHANGED',
  'LLM_VERSION_CHANGED',
  'MINIMUM_OR_THRESHOLD_CHANGED',
];

/** Outcome statuses with a label of their own. */
const OUTCOME_STATUSES: readonly OutcomeStatus[] = [
  'APPLIED',
  'UNCHANGED',
  'CONFLICT',
  'SKIPPED',
  'RESOLVED',
];

/** Skip reasons with a sentence of their own. */
const SKIP_REASONS: readonly string[] = ['NO_ORIGINAL_RUN', 'NOT_CALCULABLE', 'BASE_NOT_ANNOUNCED'];

/**
 * Translation key of the sentence for a problem code.
 * @param code the backend code of the problem
 * @returns the key under `challengeVariants.recalculation.problems`
 */
export function problemKey(code: string): string {
  return `challengeVariants.recalculation.problems.${PROBLEM_CODES.includes(code) ? code : 'unknown'}`;
}

/**
 * Translation key of the label of an outcome status.
 * @param status the status of the attempt
 * @returns the key under `challengeVariants.recalculation.status`
 */
export function outcomeStatusKey(status: OutcomeStatus): string {
  return `challengeVariants.recalculation.status.${OUTCOME_STATUSES.includes(status) ? status : 'APPLIED'}`;
}

/**
 * Translation key of the sentence for a skip reason.
 * @param reason the skip reason, or null
 * @returns the key under `challengeVariants.recalculation.skip`
 */
export function skipReasonKey(reason: string | null): string {
  return `challengeVariants.recalculation.skip.${reason !== null && SKIP_REASONS.includes(reason) ? reason : 'unknown'}`;
}

/**
 * Translation key of the sentence that says what the teacher decided.
 * @param resolution the decision, or null when there is none yet
 * @returns the key under `challengeVariants.recalculation.resolution`
 */
export function resolutionKey(resolution: ResolutionKind): string {
  return `challengeVariants.recalculation.resolution.${resolution}`;
}

/**
 * Problems carried by a refused recalculation. The case converter turns `params.problems[].item_id` into `itemId`;
 * an empty item id means the whole plan.
 * @param error the failed request
 * @returns the problems, empty when the error carries none
 */
export function recalculationProblems(error: unknown): RecalculationProblem[] {
  if (!(error instanceof ApiError)) return [];
  const raw: unknown = error.params['problems'];
  if (!Array.isArray(raw)) return [];
  return (raw as unknown[]).flatMap((entry: unknown): RecalculationProblem[] => {
    if (typeof entry !== 'object' || entry === null) return [];
    const record = entry as Record<string, unknown>;
    const code = typeof record['code'] === 'string' ? record['code'] : 'unknown';
    const itemId =
      typeof record['itemId'] === 'string' && record['itemId'] !== '' ? record['itemId'] : null;
    const message = typeof record['message'] === 'string' ? record['message'] : '';
    return [{ itemId, code, message }];
  });
}

/**
 * Says what a failed recalculation request was about, from its status and its backend code.
 * @param error the failed request
 * @returns the kind of failure
 */
export function classifyRecalculationError(error: unknown): RecalculationErrorKind {
  const status = httpStatusOf(error);
  const code = error instanceof ApiError ? error.code : null;
  if (status === 422 && code === RECALCULATION_REJECTED_CODE) return 'rejected';
  if (
    status === 409 &&
    (code === RECALCULATION_CONFLICT_CODE || code === RECALCULATION_ITEM_STALE_CODE)
  ) {
    return 'stale';
  }
  if (status === 403) return 'forbidden';
  if (status === 404) return 'not-found';
  if (status !== null && status >= 500) return 'server';
  return 'unknown';
}

/** Why the confirmation cannot be sent, or null when it can. */
export type SubmitBlock =
  'no-active-plan' | 'incompatible' | 'nothing-affected' | 'empty-reason' | 'busy';

/**
 * Why the teacher cannot confirm the recalculation now, checked in the order the teacher reads the page.
 * @param input what the page knows
 * @returns the reason, or null when the confirmation can be sent
 */
export function submitBlock(input: {
  readonly hasActivePlan: boolean;
  readonly preview: { readonly compatible: boolean; readonly affectedCount: number } | null;
  readonly reason: string;
  readonly busy: boolean;
}): SubmitBlock | null {
  if (input.busy) return 'busy';
  if (!input.hasActivePlan) return 'no-active-plan';
  if (input.preview === null) return 'nothing-affected';
  if (!input.preview.compatible) return 'incompatible';
  if (input.preview.affectedCount === 0) return 'nothing-affected';
  if (input.reason.trim().length === 0) return 'empty-reason';
  return null;
}

/** Counts of each status among the outcomes the page shows (a resolved conflict counts as resolved). */
export function outcomeCounts(
  items: readonly RecalculationOutcome[],
): Record<OutcomeStatus, number> {
  const counts: Record<OutcomeStatus, number> = {
    APPLIED: 0,
    UNCHANGED: 0,
    CONFLICT: 0,
    SKIPPED: 0,
    RESOLVED: 0,
  };
  for (const item of items) {
    counts[item.status] += 1;
  }
  return counts;
}

/**
 * Which affected-count sentence to show.
 * @param count attempts a recalculation would change
 * @returns the key suffix of `challengeVariants.recalculation.preview.affected`
 */
export function affectedKey(count: number): 'none' | 'one' | 'many' {
  if (count === 0) return 'none';
  return count === 1 ? 'one' : 'many';
}
