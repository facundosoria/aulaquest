export type MotorLifeOutcomeStatus =
  'PENDING' | 'CONFIRMED_NO_LOSS' | 'CONFIRMED_LOSS' | 'UNVERIFIED';

export type AttemptLifeOutcomePendingReason =
  'AWAITING_MANUAL_CORRECTION' | 'RESULTS_HIDDEN' | 'NOT_SETTLED';

const PENDING_REASONS: ReadonlySet<string> = new Set<AttemptLifeOutcomePendingReason>([
  'AWAITING_MANUAL_CORRECTION',
  'RESULTS_HIDDEN',
  'NOT_SETTLED',
]);

/**
 * Motor `/attempts/{attemptId}/life-outcome` wire payload (`snake_case` only; the service sets
 * `SKIP_CASE_CONVERSION`).
 */
export interface AttemptLifeOutcomeDto {
  readonly attempt_id?: string;
  readonly status?: unknown;
  readonly pending_reason?: unknown;
  readonly life_delta?: number | null;
  readonly reason?: string | null;
  readonly result_revision?: number | null;
  readonly confirmed_at?: string | null;
}

export interface ConfirmedAttemptLifeOutcome {
  readonly kind: 'confirmed';
  readonly attemptId: string;
  readonly status: 'CONFIRMED_NO_LOSS' | 'CONFIRMED_LOSS' | 'UNVERIFIED';
  /** `unknown` for `UNVERIFIED`: the result is final but Motor holds no lives data for it. */
  readonly outcome: 'no-loss' | 'loss' | 'unknown';
  readonly lifeDelta: number | null;
  readonly reason: string | null;
  readonly resultRevision: number | null;
  readonly confirmedAt: string | null;
}

export interface PendingAttemptLifeOutcome {
  readonly kind: 'pending';
  readonly attemptId: string;
  readonly status: 'PENDING';
  readonly pendingReason: AttemptLifeOutcomePendingReason | null;
  readonly lifeDelta: number | null;
  readonly reason: string | null;
  readonly resultRevision: number | null;
  readonly confirmedAt: string | null;
}

export interface StaleRevisionAttemptLifeOutcome {
  readonly kind: 'stale-revision';
  readonly attemptId: string;
  readonly expectedRevision: number;
  readonly actualRevision: number | null;
  readonly retryable: true;
}

export interface RejectedAttemptLifeOutcome {
  readonly kind: 'rejected';
  readonly reason:
    'invalid-payload' | 'unknown-status' | 'contradictory-delta' | 'attempt-mismatch';
  readonly retryable: false;
}

export interface UnavailableAttemptLifeOutcome {
  readonly kind: 'unavailable';
  readonly reason: 'not-found' | 'forbidden' | 'unimplemented';
  readonly retryable: boolean;
}

export interface ErrorAttemptLifeOutcome {
  readonly kind: 'error';
  readonly statusCode: number | null;
  readonly retryable: boolean;
}

export interface TimeoutAttemptLifeOutcome {
  readonly kind: 'timeout';
  readonly retryable: true;
}

export type AttemptLifeOutcomeState =
  | ConfirmedAttemptLifeOutcome
  | PendingAttemptLifeOutcome
  | StaleRevisionAttemptLifeOutcome
  | RejectedAttemptLifeOutcome
  | UnavailableAttemptLifeOutcome
  | ErrorAttemptLifeOutcome
  | TimeoutAttemptLifeOutcome;

export interface ParseAttemptLifeOutcomeOptions {
  readonly expectedAttemptId?: string | null;
  readonly expectedRevision?: number | null;
}

function readRecord(raw: unknown): Record<string, unknown> | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  return raw as Record<string, unknown>;
}

function readOptionalString(value: unknown): string | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'string') {
    return undefined;
  }
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : null;
}

function readOptionalFiniteNumber(value: unknown): number | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return undefined;
  }
  return Object.is(value, -0) ? 0 : value;
}

function readOptionalIntegerRevision(value: unknown): number | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) {
    return undefined;
  }
  return value;
}

/**
 * Validates and normalizes the Motor `/attempts/{attemptId}/life-outcome` payload.
 *
 * Rules:
 * - Only explicit `CONFIRMED_NO_LOSS` (with `life_delta >= 0` or null)
 *   or `CONFIRMED_LOSS` (with `life_delta < 0` or null) produces a `'confirmed'` state.
 * - `PENDING` produces `'pending'` and never unlocks attempt feedback.
 * - Contradictory signs (`CONFIRMED_NO_LOSS` with negative delta, or `CONFIRMED_LOSS` with zero/positive
 *   when present), unknown statuses, or mismatched attempt IDs are rejected safely.
 * - When `expectedRevision` is provided (e.g. after a grade adjustment/reversal), a confirmed payload
 *   whose `result_revision` differs is marked `'stale-revision'` so outdated confirmation is never used.
 */
export function parseAttemptLifeOutcome(
  raw: unknown,
  options: ParseAttemptLifeOutcomeOptions = {},
): AttemptLifeOutcomeState {
  const record = readRecord(raw);
  if (!record) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const rawAttemptId = readOptionalString(record['attempt_id']);
  const expectedAttemptId = readOptionalString(options.expectedAttemptId);
  if (rawAttemptId === undefined) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }
  if (expectedAttemptId && rawAttemptId && rawAttemptId !== expectedAttemptId) {
    return { kind: 'rejected', reason: 'attempt-mismatch', retryable: false };
  }

  const attemptId = rawAttemptId ?? expectedAttemptId ?? '';
  if (!attemptId) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const status = record['status'];
  if (typeof status !== 'string') {
    return { kind: 'rejected', reason: 'unknown-status', retryable: false };
  }

  const rawPendingReason = readOptionalString(record['pending_reason']);
  const lifeDelta = readOptionalFiniteNumber(record['life_delta']);
  const reason = readOptionalString(record['reason']);
  const resultRevision = readOptionalIntegerRevision(record['result_revision']);
  const confirmedAt = readOptionalString(record['confirmed_at']);

  if (
    rawPendingReason === undefined ||
    lifeDelta === undefined ||
    reason === undefined ||
    resultRevision === undefined ||
    confirmedAt === undefined
  ) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const pendingReason =
    rawPendingReason && PENDING_REASONS.has(rawPendingReason)
      ? (rawPendingReason as AttemptLifeOutcomePendingReason)
      : null;

  if (status === 'PENDING') {
    return {
      kind: 'pending',
      attemptId,
      status: 'PENDING',
      pendingReason,
      lifeDelta,
      reason,
      resultRevision,
      confirmedAt,
    };
  }

  if (status === 'UNVERIFIED') {
    // A closure Motor can never confirm (e.g. settled before it tracked lives): the result is
    // final, so it is shown, but there is no lives data to report.
    return {
      kind: 'confirmed',
      attemptId,
      status: 'UNVERIFIED',
      outcome: 'unknown',
      lifeDelta: null,
      reason,
      resultRevision,
      confirmedAt,
    };
  }

  if (status !== 'CONFIRMED_NO_LOSS' && status !== 'CONFIRMED_LOSS') {
    return { kind: 'rejected', reason: 'unknown-status', retryable: false };
  }

  const expectedRevision = options.expectedRevision ?? null;
  if (
    expectedRevision !== null &&
    expectedRevision !== undefined &&
    resultRevision !== expectedRevision
  ) {
    return {
      kind: 'stale-revision',
      attemptId,
      expectedRevision,
      actualRevision: resultRevision,
      retryable: true,
    };
  }

  if (status === 'CONFIRMED_NO_LOSS') {
    if (lifeDelta !== null && lifeDelta < 0) {
      return { kind: 'rejected', reason: 'contradictory-delta', retryable: false };
    }
    return {
      kind: 'confirmed',
      attemptId,
      status: 'CONFIRMED_NO_LOSS',
      outcome: 'no-loss',
      lifeDelta,
      reason,
      resultRevision,
      confirmedAt,
    };
  }

  if (lifeDelta !== null && lifeDelta >= 0) {
    return { kind: 'rejected', reason: 'contradictory-delta', retryable: false };
  }

  return {
    kind: 'confirmed',
    attemptId,
    status: 'CONFIRMED_LOSS',
    outcome: 'loss',
    lifeDelta,
    reason,
    resultRevision,
    confirmedAt,
  };
}

export function isLifeOutcomeConfirmed(
  state: AttemptLifeOutcomeState | null | undefined,
): state is ConfirmedAttemptLifeOutcome {
  return state?.kind === 'confirmed';
}

/** Whether Motor withholds the outcome because the challenge hides results until close. */
export function isLifeOutcomeResultsHidden(
  state: AttemptLifeOutcomeState | null | undefined,
): boolean {
  return state?.kind === 'pending' && state.pendingReason === 'RESULTS_HIDDEN';
}

export function canRetryLifeOutcome(state: AttemptLifeOutcomeState | null | undefined): boolean {
  if (!state || state.kind === 'confirmed') {
    return false;
  }
  if (state.kind === 'pending') {
    return true;
  }
  return state.retryable;
}

/** Action label for re-checking a pending or unconfirmed outcome. */
export function lifeOutcomeRetryLabelKey(
  state: AttemptLifeOutcomeState | null | undefined,
): string {
  if (isLifeOutcomeResultsHidden(state)) {
    return 'attemptResult.refreshResult';
  }
  return 'common.actions.retry';
}

/** What {@link awaitsManualCorrection} reads of an attempt result. */
export interface AttemptStatusOf {
  readonly attemptId: string;
  readonly status: string;
}

/**
 * Whether the attempt still waits for a professor to grade it (`UNDER_REVIEW`), so its life outcome
 * has nothing to wait for yet. Motor decides the lives only once the professor grades: until then it
 * answers `PENDING` with no result revision on purpose, which can last days (#2433). The pages do not
 * ask Motor for such an attempt and show its state instead of the lives wait. A result counts only
 * when it is the one of this attempt.
 * @param result the result read for the page, if any
 * @param attemptId the attempt of the page
 * @returns true while the professor still has to grade this attempt
 */
export function awaitsManualCorrection(
  result: AttemptStatusOf | null | undefined,
  attemptId: string,
): boolean {
  return result?.attemptId === attemptId && result.status === 'UNDER_REVIEW';
}

/**
 * Returns the i18n key for the pending life-outcome title. When results are hidden until close
 * (`RESULTS_HIDDEN`), uses the hidden-results title instead of mentioning lives.
 */
export function lifeOutcomePendingTitleKey(
  state: AttemptLifeOutcomeState | null | undefined,
): string {
  if (isLifeOutcomeResultsHidden(state)) {
    return 'practicalReview.states.hidden.title';
  }
  return 'practicalReview.states.lifePending.title';
}

/**
 * Returns the i18n key for the pending life-outcome explanation, using the hidden-results copy for
 * `RESULTS_HIDDEN` (which avoids mentioning lives on exams), Motor's `pending_reason` for other
 * reasons (`AWAITING_MANUAL_CORRECTION`, `NOT_SETTLED`), and falling back to the generic pending
 * body otherwise.
 */
export function lifeOutcomePendingBodyKey(
  state: AttemptLifeOutcomeState | null | undefined,
): string {
  if (isLifeOutcomeResultsHidden(state)) {
    return 'practicalReview.states.hidden.body';
  }
  if (state?.kind === 'pending' && state.pendingReason) {
    return `practicalReview.states.lifePending.reasons.${state.pendingReason}`;
  }
  return 'practicalReview.states.lifePending.body';
}
